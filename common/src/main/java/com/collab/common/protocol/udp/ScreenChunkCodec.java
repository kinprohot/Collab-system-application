package com.collab.common.protocol.udp;

import com.collab.common.exception.ProtocolException;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.CRC32;

/**
 * Binary codec for fragmented P2P UDP screen-sharing JPEG frames:
 * {@code [24B Header][fragment bytes <= 1200B][4B CRC32]}. Total datagram <= 1228 bytes (< 1400B MTU).
 */
public final class ScreenChunkCodec {

    public static final short MAGIC = 0x4353; // "CS"
    public static final byte VERSION = 1;
    public static final int HEADER_BYTES = 24;
    public static final int TRAILER_BYTES = 4;
    public static final int MAX_FRAG_BYTES = 1200;
    public static final int MAX_TOTAL_FRAGS = 200;
    public static final int FLAG_END_OF_FRAME = 0x01;

    private ScreenChunkCodec() {
    }

    public static byte[] encode(ScreenChunkPacket pkt) {
        byte[] frag = pkt.fragmentData() == null ? new byte[0] : pkt.fragmentData();
        if (frag.length == 0 || frag.length > MAX_FRAG_BYTES) {
            throw new ProtocolException("Invalid screen fragment size: " + frag.length);
        }
        if (pkt.totalFrags() <= 0 || pkt.totalFrags() > MAX_TOTAL_FRAGS
                || pkt.fragIdx() < 0 || pkt.fragIdx() >= pkt.totalFrags()) {
            throw new ProtocolException("Invalid fragment indices: " + pkt.fragIdx() + "/" + pkt.totalFrags());
        }
        int totalLen = HEADER_BYTES + frag.length + TRAILER_BYTES;
        ByteBuffer buf = ByteBuffer.allocate(totalLen);
        buf.putShort(MAGIC);
        buf.put(VERSION);
        buf.put((byte) pkt.flags());
        buf.putInt(pkt.streamId());
        buf.putInt((int) pkt.frameId());
        buf.putShort((short) pkt.fragIdx());
        buf.putShort((short) pkt.totalFrags());
        buf.putLong(pkt.captureTsMs());
        buf.put(frag);

        CRC32 crc = new CRC32();
        crc.update(buf.array(), 0, HEADER_BYTES + frag.length);
        buf.putInt((int) crc.getValue());
        return buf.array();
    }

    public static ScreenChunkPacket decode(byte[] datagram, int length) {
        if (datagram == null || length < HEADER_BYTES + 1 + TRAILER_BYTES
                || length > HEADER_BYTES + MAX_FRAG_BYTES + TRAILER_BYTES || length > datagram.length) {
            throw new ProtocolException("Invalid screen UDP datagram length: " + length);
        }
        int bodyEnd = length - TRAILER_BYTES;
        CRC32 crc = new CRC32();
        crc.update(datagram, 0, bodyEnd);
        ByteBuffer buf = ByteBuffer.wrap(datagram, 0, length);
        int expectedCrc = buf.getInt(bodyEnd);
        if ((int) crc.getValue() != expectedCrc) {
            throw new ProtocolException("Screen chunk CRC32 mismatch");
        }

        short magic = buf.getShort();
        if (magic != MAGIC) {
            throw new ProtocolException("Invalid screen chunk magic");
        }
        byte version = buf.get();
        if (version != VERSION) {
            throw new ProtocolException("Unsupported screen chunk version: " + version);
        }
        int flags = buf.get() & 0xFF;
        int streamId = buf.getInt();
        long frameId = Integer.toUnsignedLong(buf.getInt());
        int fragIdx = Short.toUnsignedInt(buf.getShort());
        int totalFrags = Short.toUnsignedInt(buf.getShort());
        long captureTsMs = buf.getLong();

        if (totalFrags <= 0 || totalFrags > MAX_TOTAL_FRAGS || fragIdx >= totalFrags) {
            throw new ProtocolException("Out-of-bounds fragment index: " + fragIdx + "/" + totalFrags);
        }
        byte[] frag = new byte[bodyEnd - HEADER_BYTES];
        buf.get(frag);
        return new ScreenChunkPacket(flags, streamId, frameId, fragIdx, totalFrags, captureTsMs, frag);
    }

    public record ScreenChunkPacket(
            int flags,
            int streamId,
            long frameId,
            int fragIdx,
            int totalFrags,
            long captureTsMs,
            byte[] fragmentData
    ) {
        public ScreenChunkPacket {
            fragmentData = fragmentData == null ? new byte[0] : Arrays.copyOf(fragmentData, fragmentData.length);
        }
    }
}
