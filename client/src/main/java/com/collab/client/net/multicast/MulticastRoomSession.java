package com.collab.client.net.multicast;

import com.collab.common.config.AppConfig;
import com.collab.common.protocol.udp.MulticastPacketCodec;
import com.collab.common.protocol.udp.MulticastPacketCodec.MulticastPacket;
import com.collab.common.protocol.udp.MulticastPacketCodec.MulticastType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.StandardProtocolFamily;
import java.net.StandardSocketOptions;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.channels.MembershipKey;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * IPv4 UDP Multicast room sender/listener supporting bounded slide assembly, presenter scoping,
 * UTF-8 safe announcement limits, and deduplication.
 */
public final class MulticastRoomSession implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(MulticastRoomSession.class);
    public static final int DEFAULT_TTL = 1;
    public static final int MIN_TTL = 1;
    public static final int MAX_TTL = 255;
    private static final int MAX_FRAG_BYTES = 1150;
    private static final int MAX_PENDING_SLIDES = 4;
    private static final long SLIDE_TTL_MS = 2_500L;

    private final int roomId;
    private final InetAddress groupAddress;
    private final int port;
    private final NetworkInterface networkInterface;
    private final DatagramChannel channel;
    private final MembershipKey membershipKey;
    private final AtomicInteger idSeq = new AtomicInteger(1);
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final Set<String> seenKeys = ConcurrentHashMap.newKeySet();
    private final Map<String, PendingSlideSlot> pendingSlides = new LinkedHashMap<>();
    private final ExecutorService rxPool = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "mcast-rx-" + System.nanoTime());
        t.setDaemon(true);
        return t;
    });

    private volatile MulticastListener listener;
    private volatile Integer expectedPresenterId;

    /**
     * Creates a multicast session with TTL = 1 (LAN only). Equivalent to
     * {@link #MulticastRoomSession(int, String, int, NetworkInterface, int)} with {@code ttl=1}.
     */
    public MulticastRoomSession(int roomId, String groupIp, int port, NetworkInterface networkInterface)
            throws IOException {
        this(roomId, groupIp, port, networkInterface, DEFAULT_TTL);
    }

    /**
     * Reads {@code MULTICAST_INTERFACE} (default {@code auto}) and {@code MULTICAST_TTL} (default {@code 1},
     * valid range {@code 1..255}) from {@link AppConfig} and opens a multicast room session.
     */
    public static MulticastRoomSession fromConfig(int roomId, String groupIp, int port, AppConfig config)
            throws IOException {
        if (config == null) {
            throw new IllegalArgumentException("AppConfig must not be null");
        }
        NetworkInterface nic = MulticastNetworkSelector.select(config.getString("MULTICAST_INTERFACE", "auto"));
        int ttl = resolveTtl(config);
        return new MulticastRoomSession(roomId, groupIp, port, nic, ttl);
    }

    /**
     * Resolves {@code MULTICAST_TTL} from config (default 1) and validates that it lies within [1, 255].
     */
    public static int resolveTtl(AppConfig config) {
        if (config == null) {
            return DEFAULT_TTL;
        }
        return validateTtl(config.getInt("MULTICAST_TTL", DEFAULT_TTL));
    }

    public static int validateTtl(int ttl) {
        if (ttl < MIN_TTL || ttl > MAX_TTL) {
            throw new IllegalArgumentException(
                    "MULTICAST_TTL must be in [1, 255], got: " + ttl);
        }
        return ttl;
    }

    /**
     * Creates a multicast session with an explicit IP_MULTICAST_TTL.
     *
     * @param ttl IP_MULTICAST_TTL in the range [1, 255].  TTL=1 is LAN-only (default).
     *            Values above 1 allow the datagram to cross routers but require
     *            matching router/firewall configuration.
     * @throws IllegalArgumentException if {@code ttl} is outside [1, 255]
     */
    public MulticastRoomSession(int roomId, String groupIp, int port, NetworkInterface networkInterface, int ttl)
            throws IOException {
        validateTtl(ttl);
        this.roomId = roomId;
        this.groupAddress = InetAddress.getByName(groupIp);
        this.port = port;
        this.networkInterface = networkInterface;
        DatagramChannel opened = null;
        MembershipKey key;
        try {
            opened = DatagramChannel.open(StandardProtocolFamily.INET)
                    .setOption(StandardSocketOptions.SO_REUSEADDR, true)
                    .setOption(StandardSocketOptions.IP_MULTICAST_IF, networkInterface)
                    .setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true)
                    .setOption(StandardSocketOptions.IP_MULTICAST_TTL, ttl);
            opened.bind(new InetSocketAddress(port));
            key = opened.join(groupAddress, networkInterface);
        } catch (IOException | RuntimeException ex) {
            if (opened != null) {
                try {
                    opened.close();
                } catch (IOException ignored) {
                }
            }
            rxPool.shutdownNow();
            throw ex;
        }
        this.channel = opened;
        this.membershipKey = key;
    }

    public void setListener(MulticastListener listener) {
        this.listener = listener;
    }

    public void setExpectedPresenterId(Integer presenterId) {
        this.expectedPresenterId = presenterId;
    }

    public void startListening() {
        rxPool.submit(this::receiveLoop);
    }

    public void sendAnnouncement(int presenterId, String message) throws IOException {
        int msgId = idSeq.getAndIncrement();
        byte[] payload = truncateUtf8(message == null ? "" : message, MulticastPacketCodec.MAX_PAYLOAD_BYTES);
        byte[] wire = MulticastPacketCodec.encode(new MulticastPacket(
                MulticastType.ANNOUNCE, roomId, presenterId, msgId, 0, 1, payload));
        InetSocketAddress target = new InetSocketAddress(groupAddress, port);
        channel.send(ByteBuffer.wrap(wire), target);
        channel.send(ByteBuffer.wrap(wire), target);
    }

    public void sendSlideImage(int presenterId, byte[] imageBytes) throws IOException {
        int slideId = idSeq.getAndIncrement();
        int totalFrags = Math.max(1, (imageBytes.length + MAX_FRAG_BYTES - 1) / MAX_FRAG_BYTES);
        if (totalFrags > MulticastPacketCodec.MAX_TOTAL_FRAGS) {
            throw new IllegalArgumentException("Slide image exceeds multicast fragment cap");
        }
        InetSocketAddress target = new InetSocketAddress(groupAddress, port);
        for (int i = 0; i < totalFrags; i++) {
            int start = i * MAX_FRAG_BYTES;
            int len = Math.min(MAX_FRAG_BYTES, imageBytes.length - start);
            byte[] slice = new byte[len];
            System.arraycopy(imageBytes, start, slice, 0, len);
            byte[] wire = MulticastPacketCodec.encode(new MulticastPacket(
                    MulticastType.SLIDE_FRAG, roomId, presenterId, slideId, i, totalFrags, slice));
            channel.send(ByteBuffer.wrap(wire), target);
        }
    }

    private void receiveLoop() {
        ByteBuffer buf = ByteBuffer.allocate(2048);
        while (running.get() && channel.isOpen()) {
            try {
                buf.clear();
                channel.receive(buf);
                buf.flip();
                byte[] data = new byte[buf.remaining()];
                buf.get(data);
                MulticastPacket pkt = MulticastPacketCodec.decode(data, data.length);
                if (pkt.roomId() != roomId) {
                    continue;
                }
                Integer expected = expectedPresenterId;
                if (expected != null && pkt.presenterId() != expected) {
                    continue;
                }
                handlePacket(pkt);
            } catch (IOException ex) {
                if (running.get()) {
                    log.debug("Multicast receive loop closed: {}", ex.getMessage());
                }
            } catch (RuntimeException ex) {
                log.debug("Ignored invalid multicast packet: {}", ex.getMessage());
            }
        }
    }

    private void handlePacket(MulticastPacket pkt) {
        String dedupKey = pkt.type().code() + ":" + pkt.presenterId() + ":" + pkt.msgOrSlideId() + ":" + pkt.fragIdx();
        if (!seenKeys.add(dedupKey)) {
            return;
        }
        if (seenKeys.size() > 2000) {
            seenKeys.clear();
        }
        MulticastListener l = listener;
        if (l == null) {
            return;
        }
        switch (pkt.type()) {
            case ANNOUNCE -> l.onAnnouncement(pkt.presenterId(),
                    new String(pkt.payload(), StandardCharsets.UTF_8));
            case SLIDE_FRAG -> handleSlideFragment(pkt, l);
            case END -> l.onPresentationEnded(pkt.presenterId());
            default -> {
            }
        }
    }

    private void handleSlideFragment(MulticastPacket pkt, MulticastListener l) {
        long now = System.currentTimeMillis();
        String key = pkt.presenterId() + ":" + pkt.msgOrSlideId();
        byte[][] parts;
        synchronized (pendingSlides) {
            pendingSlides.entrySet().removeIf(e -> (now - e.getValue().createdAtMs) > SLIDE_TTL_MS);
            PendingSlideSlot slot = pendingSlides.get(key);
            if (slot == null) {
                while (pendingSlides.size() >= MAX_PENDING_SLIDES) {
                    Iterator<String> it = pendingSlides.keySet().iterator();
                    it.next();
                    it.remove();
                }
                slot = new PendingSlideSlot(new byte[pkt.totalFrags()][], now);
                pendingSlides.put(key, slot);
            }
            parts = slot.parts;
            if (parts.length != pkt.totalFrags()) {
                pendingSlides.remove(key);
                return;
            }
            parts[pkt.fragIdx()] = pkt.payload();
            for (byte[] p : parts) {
                if (p == null) {
                    return;
                }
            }
            pendingSlides.remove(key);
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            baos.writeBytes(p);
        }
        l.onSlideReceived(pkt.presenterId(), baos.toByteArray());
    }

    private static byte[] truncateUtf8(String text, int maxBytes) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_8);
        if (raw.length <= maxBytes) {
            return raw;
        }
        int end = maxBytes;
        while (end > 0 && (raw[end] & 0xC0) == 0x80) {
            end--;
        }
        byte[] sliced = new byte[end];
        System.arraycopy(raw, 0, sliced, 0, end);
        return sliced;
    }

    public NetworkInterface getNetworkInterface() {
        return networkInterface;
    }

    public int getTimeToLive() throws IOException {
        return channel.getOption(StandardSocketOptions.IP_MULTICAST_TTL);
    }

    @Override
    public void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        try {
            membershipKey.drop();
        } catch (Exception ignored) {
        }
        try {
            channel.close();
        } catch (IOException ignored) {
        }
        rxPool.shutdownNow();
    }

    private record PendingSlideSlot(byte[][] parts, long createdAtMs) {
    }

    public interface MulticastListener {
        default void onAnnouncement(int presenterId, String message) {
        }

        default void onSlideReceived(int presenterId, byte[] imageBytes) {
        }

        default void onPresentationEnded(int presenterId) {
        }
    }
}
