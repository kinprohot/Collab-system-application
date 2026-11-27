package com.collab.client.net.udp;

import com.collab.common.protocol.udp.ScreenChunkCodec;
import com.collab.common.protocol.udp.ScreenChunkCodec.ScreenChunkPacket;
import com.collab.common.protocol.udp.VoicePacketCodec;
import com.collab.common.protocol.udp.VoicePacketCodec.VoicePacket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Ephemeral-port UDP transport managing voice PCM streams (with {@link JitterBuffer})
 * and fragmented JPEG screen streams (with {@link ScreenFrameReassembler}).
 */
public final class UdpMediaTransport implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(UdpMediaTransport.class);
    private static final int MAX_UDP_READ = 2048;

    private final DatagramSocket voiceSocket;
    private final DatagramSocket screenSocket;
    private final JitterBuffer jitterBuffer = new JitterBuffer(3, 24, JavaxSoundAudioIO.FRAME_BYTES);
    private final ScreenFrameReassembler screenReassembler = new ScreenFrameReassembler(3, 250L);
    private final AtomicLong voiceSeq = new AtomicLong(1);
    private final AtomicLong screenFrameId = new AtomicLong(1);
    private final AtomicBoolean running = new AtomicBoolean(true);
    private final AtomicBoolean receiversStarted = new AtomicBoolean(false);
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "udp-media-" + System.nanoTime());
        t.setDaemon(true);
        return t;
    });

    private volatile Consumer<byte[]> screenFrameListener;
    private volatile Consumer<byte[]> voiceFrameListener;
    private volatile InetAddress expectedPeerAddress;

    public UdpMediaTransport() throws IOException {
        DatagramSocket v = null;
        try {
            v = new DatagramSocket(0);
            this.screenSocket = new DatagramSocket(0);
            this.voiceSocket = v;
        } catch (IOException | RuntimeException ex) {
            if (v != null) {
                v.close();
            }
            pool.shutdownNow();
            throw ex;
        }
    }

    public int getVoicePort() {
        return voiceSocket.getLocalPort();
    }

    public int getScreenPort() {
        return screenSocket.getLocalPort();
    }

    public JitterBuffer getJitterBuffer() {
        return jitterBuffer;
    }

    public void setExpectedPeerAddress(String peerHost) {
        if (peerHost == null || peerHost.isBlank()) {
            this.expectedPeerAddress = null;
            return;
        }
        try {
            this.expectedPeerAddress = InetAddress.getByName(peerHost);
        } catch (IOException ex) {
            this.expectedPeerAddress = null;
        }
    }

    public void resetPlaybackState() {
        jitterBuffer.reset();
        screenReassembler.reset();
        expectedPeerAddress = null;
    }

    public void startReceivers(Consumer<byte[]> onVoicePcmFrame, Consumer<byte[]> onScreenJpegFrame) {
        this.voiceFrameListener = onVoicePcmFrame;
        this.screenFrameListener = onScreenJpegFrame;
        if (receiversStarted.compareAndSet(false, true)) {
            pool.submit(this::voiceReceiveLoop);
            pool.submit(this::screenReceiveLoop);
        }
    }

    public void sendVoiceFrame(String targetIp, int targetPort, int streamId, byte[] pcmBytes) throws IOException {
        long seq = voiceSeq.getAndIncrement();
        byte[] wire = VoicePacketCodec.encode(
                new VoicePacket(0, 1, streamId, seq, System.nanoTime() / 1000L, pcmBytes));
        DatagramPacket dp = new DatagramPacket(wire, wire.length, InetAddress.getByName(targetIp), targetPort);
        voiceSocket.send(dp);
    }

    public void sendScreenFrame(String targetIp, int targetPort, int streamId, byte[] jpegBytes) throws IOException {
        long fid = screenFrameId.getAndIncrement();
        List<ScreenChunkPacket> frags = ScreenFrameReassembler.fragment(
                streamId, fid, System.currentTimeMillis(), jpegBytes, ScreenChunkCodec.MAX_FRAG_BYTES);
        InetAddress addr = InetAddress.getByName(targetIp);
        for (ScreenChunkPacket frag : frags) {
            byte[] wire = ScreenChunkCodec.encode(frag);
            screenSocket.send(new DatagramPacket(wire, wire.length, addr, targetPort));
        }
    }

    public void sendKeepAlive(String targetIp, int voicePort, int screenPort) throws IOException {
        if (voicePort > 0) {
            byte[] voiceKa = VoicePacketCodec.encode(
                    new VoicePacket(VoicePacketCodec.FLAG_KEEPALIVE, 1, 0, 0L, 0L, new byte[0]));
            voiceSocket.send(new DatagramPacket(voiceKa, voiceKa.length,
                    new InetSocketAddress(targetIp, voicePort)));
        }
        if (screenPort > 0) {
            byte[] scrKa = ScreenChunkCodec.encode(
                    new ScreenChunkPacket(0, 0, 0L, 0, 1, 0L, new byte[]{0x00}));
            screenSocket.send(new DatagramPacket(scrKa, scrKa.length,
                    new InetSocketAddress(targetIp, screenPort)));
        }
    }

    private boolean isAuthorizedSource(DatagramPacket dp) {
        InetAddress expected = expectedPeerAddress;
        return expected == null || expected.equals(dp.getAddress());
    }

    private void voiceReceiveLoop() {
        byte[] buf = new byte[MAX_UDP_READ];
        while (running.get() && !voiceSocket.isClosed()) {
            try {
                DatagramPacket dp = new DatagramPacket(buf, buf.length);
                voiceSocket.receive(dp);
                if (!isAuthorizedSource(dp)) {
                    continue;
                }
                VoicePacket pkt = VoicePacketCodec.decode(dp.getData(), dp.getLength());
                if ((pkt.flags() & VoicePacketCodec.FLAG_KEEPALIVE) != 0 || pkt.pcmData().length == 0) {
                    continue;
                }
                jitterBuffer.offer(pkt.seqNum(), pkt.pcmData());
                byte[] ready = jitterBuffer.poll();
                Consumer<byte[]> listener = voiceFrameListener;
                if (ready != null && listener != null) {
                    listener.accept(ready);
                }
            } catch (IOException ex) {
                if (running.get()) {
                    log.debug("Voice UDP receive ended: {}", ex.getMessage());
                }
            } catch (RuntimeException ex) {
                log.debug("Dropped malformed voice packet: {}", ex.getMessage());
            }
        }
    }

    private void screenReceiveLoop() {
        byte[] buf = new byte[MAX_UDP_READ];
        while (running.get() && !screenSocket.isClosed()) {
            try {
                DatagramPacket dp = new DatagramPacket(buf, buf.length);
                screenSocket.receive(dp);
                if (!isAuthorizedSource(dp)) {
                    continue;
                }
                ScreenChunkPacket pkt = ScreenChunkCodec.decode(dp.getData(), dp.getLength());
                if (pkt.frameId() == 0L) {
                    continue;
                }
                screenReassembler.accept(pkt, System.currentTimeMillis()).ifPresent(jpeg -> {
                    Consumer<byte[]> listener = screenFrameListener;
                    if (listener != null) {
                        listener.accept(jpeg);
                    }
                });
            } catch (IOException ex) {
                if (running.get()) {
                    log.debug("Screen UDP receive ended: {}", ex.getMessage());
                }
            } catch (RuntimeException ex) {
                log.debug("Dropped corrupt screen fragment: {}", ex.getMessage());
            }
        }
    }

    @Override
    public void close() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        voiceSocket.close();
        screenSocket.close();
        pool.shutdownNow();
    }
}
