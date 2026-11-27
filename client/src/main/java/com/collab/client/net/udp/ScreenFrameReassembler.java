package com.collab.client.net.udp;

import com.collab.common.protocol.udp.ScreenChunkCodec;
import com.collab.common.protocol.udp.ScreenChunkCodec.ScreenChunkPacket;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Fragments JPEG frames into MTU-safe chunks and reassembles them with bounded slots,
 * stale/corrupt frame eviction, and JPEG marker validation.
 */
public final class ScreenFrameReassembler {

    private final int maxPendingFrames;
    private final long frameTtlMs;
    private final Map<Long, AssemblySlot> pending = new LinkedHashMap<>();
    private long latestCompletedFrameId = -1L;
    private long lastCompletedAtMs = 0L;

    public ScreenFrameReassembler() {
        this(3, 250L);
    }

    public ScreenFrameReassembler(int maxPendingFrames, long frameTtlMs) {
        this.maxPendingFrames = maxPendingFrames;
        this.frameTtlMs = frameTtlMs;
    }

    public static List<ScreenChunkPacket> fragment(
            int streamId, long frameId, long captureTsMs, byte[] jpegBytes, int maxFragBytes) {
        int fragSize = Math.max(256, Math.min(maxFragBytes, ScreenChunkCodec.MAX_FRAG_BYTES));
        int totalFrags = (jpegBytes.length + fragSize - 1) / fragSize;
        if (totalFrags > ScreenChunkCodec.MAX_TOTAL_FRAGS) {
            throw new IllegalArgumentException("JPEG frame too large for UDP fragmentation: " + totalFrags + " frags");
        }
        List<ScreenChunkPacket> list = new ArrayList<>(totalFrags);
        for (int idx = 0; idx < totalFrags; idx++) {
            int start = idx * fragSize;
            int len = Math.min(fragSize, jpegBytes.length - start);
            byte[] slice = new byte[len];
            System.arraycopy(jpegBytes, start, slice, 0, len);
            int flags = (idx == totalFrags - 1) ? ScreenChunkCodec.FLAG_END_OF_FRAME : 0;
            list.add(new ScreenChunkPacket(flags, streamId, frameId, idx, totalFrags, captureTsMs, slice));
        }
        return list;
    }

    public synchronized Optional<byte[]> accept(ScreenChunkPacket packet, long nowMs) {
        if (packet == null || packet.frameId() <= latestCompletedFrameId) {
            return Optional.empty();
        }
        if (latestCompletedFrameId >= 0
                && packet.frameId() > latestCompletedFrameId + 10_000L
                && (nowMs - lastCompletedAtMs) < 5_000L) {
            return Optional.empty();
        }
        evictExpired(nowMs);

        AssemblySlot slot = pending.get(packet.frameId());
        if (slot == null) {
            while (pending.size() >= maxPendingFrames) {
                Iterator<Long> it = pending.keySet().iterator();
                it.next();
                it.remove();
            }
            slot = new AssemblySlot(packet.totalFrags(), nowMs);
            pending.put(packet.frameId(), slot);
        }

        if (slot.totalFrags != packet.totalFrags()) {
            pending.remove(packet.frameId());
            return Optional.empty();
        }

        slot.put(packet.fragIdx(), packet.fragmentData());
        if (!slot.isComplete()) {
            return Optional.empty();
        }

        byte[] assembled = slot.assemble();
        pending.remove(packet.frameId());
        latestCompletedFrameId = packet.frameId();
        lastCompletedAtMs = nowMs;
        long completedCutoff = latestCompletedFrameId;
        pending.keySet().removeIf(id -> id < completedCutoff);

        if (!hasValidJpegMarkers(assembled)) {
            return Optional.empty();
        }
        return Optional.of(assembled);
    }

    public synchronized void reset() {
        pending.clear();
        latestCompletedFrameId = -1L;
        lastCompletedAtMs = 0L;
    }

    private void evictExpired(long nowMs) {
        pending.entrySet().removeIf(e -> (nowMs - e.getValue().createdAtMs) > frameTtlMs);
    }

    private static boolean hasValidJpegMarkers(byte[] data) {
        if (data.length < 4) {
            return false;
        }
        boolean soi = (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8;
        boolean eoi = (data[data.length - 2] & 0xFF) == 0xFF && (data[data.length - 1] & 0xFF) == 0xD9;
        return soi && eoi;
    }

    private static final class AssemblySlot {
        private final int totalFrags;
        private final long createdAtMs;
        private final byte[][] parts;
        private int receivedCount;

        private AssemblySlot(int totalFrags, long createdAtMs) {
            this.totalFrags = totalFrags;
            this.createdAtMs = createdAtMs;
            this.parts = new byte[totalFrags][];
        }

        private void put(int idx, byte[] bytes) {
            if (idx >= 0 && idx < totalFrags && parts[idx] == null) {
                parts[idx] = bytes;
                receivedCount++;
            }
        }

        private boolean isComplete() {
            return receivedCount == totalFrags;
        }

        private byte[] assemble() {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            for (byte[] part : parts) {
                baos.writeBytes(part);
            }
            return baos.toByteArray();
        }
    }
}
