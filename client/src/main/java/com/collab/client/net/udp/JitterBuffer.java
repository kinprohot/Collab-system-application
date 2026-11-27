package com.collab.client.net.udp;

import java.util.Arrays;
import java.util.TreeMap;

/**
 * Thread-safe bounded UDP voice jitter buffer reordering sequence numbers and generating silence PLC on packet loss.
 */
public final class JitterBuffer {

    private final int playoutDelayFrames;
    private final int maxCapacity;
    private final int frameBytes;
    private final TreeMap<Long, byte[]> queue = new TreeMap<>();

    private long nextExpectedSeq = -1L;
    private boolean primed = false;

    public JitterBuffer(int playoutDelayFrames, int maxCapacity, int frameBytes) {
        if (playoutDelayFrames <= 0 || maxCapacity < playoutDelayFrames || frameBytes <= 0) {
            throw new IllegalArgumentException("Invalid jitter buffer bounds");
        }
        this.playoutDelayFrames = playoutDelayFrames;
        this.maxCapacity = maxCapacity;
        this.frameBytes = frameBytes;
    }

    public synchronized void offer(long seqNum, byte[] pcmData) {
        if (pcmData == null) {
            return;
        }
        if (nextExpectedSeq == -1L) {
            nextExpectedSeq = seqNum;
        }
        if (primed && seqNum < nextExpectedSeq) {
            return; // drop stale late packet
        }
        if (queue.size() >= maxCapacity) {
            long droppedSeq = queue.firstKey();
            queue.pollFirstEntry();
            if (droppedSeq >= nextExpectedSeq) {
                nextExpectedSeq = droppedSeq + 1;
            }
        }
        queue.put(seqNum, Arrays.copyOf(pcmData, pcmData.length));
        if (!primed && queue.size() >= playoutDelayFrames) {
            nextExpectedSeq = queue.firstKey();
            primed = true;
        }
    }

    public synchronized byte[] poll() {
        if (!primed) {
            return null;
        }
        if (queue.isEmpty()) {
            primed = false;
            return new byte[frameBytes];
        }
        byte[] exact = queue.remove(nextExpectedSeq);
        nextExpectedSeq++;
        if (exact != null) {
            return exact;
        }
        // Packet loss concealment (silence frame)
        return new byte[frameBytes];
    }

    public synchronized void reset() {
        queue.clear();
        nextExpectedSeq = -1L;
        primed = false;
    }

    public synchronized int size() {
        return queue.size();
    }
}
