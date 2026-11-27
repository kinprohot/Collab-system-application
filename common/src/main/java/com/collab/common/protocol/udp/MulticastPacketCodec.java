package com.collab.common.protocol.udp;

import com.collab.common.exception.ProtocolException;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.zip.CRC32;

/**
 * Binary codec for UDP Multicast room announcements and slide broadcasts (<= 1228B total).
 */
public final class MulticastPacketCodec {

    public static final short MAGIC = 0x434D; // "CM"
    public static final byte VERSION = 1;
    public static final int HEADER_BYTES = 24;
    public static final int TRAILER_BYTES = 4;
    public static final int MAX_PAYLOAD_BYTES = 1200;
    public static final int MAX_TOTAL_FRAGS = 200;

    private MulticastPacketCodec() {
    }

    public static byte[] encode(MulticastPacket packet) {
        byte[] payload = packet.payload() == null ? new byte[0] : packet.payload();
        if (payload.length > MAX_PAYLOAD_BYTES) {
            throw new ProtocolException("Multicast payload exceeds " + MAX_PAYLOAD_BYTES);
        }
        if (packet.totalFrags() <= 0 || packet.totalFrags() > MAX_TOTAL_FRAGS
                || packet.fragIdx() < 0 || packet.fragIdx() >= packet.totalFrags()) {
            throw new ProtocolException("Invalid multicast fragment range");
        }
        int totalLen = HEADER_BYTES + payload.length + TRAILER_BYTES;
        ByteBuffer buf = ByteBuffer.allocate(totalLen);
        buf.putShort(MAGIC);
        buf.put(VERSION);
        buf.put(packet.type().code());
        buf.putInt(packet.roomId());
        buf.putInt(packet.presenterId());
        buf.putInt(packet.msgOrSlideId());
        buf.putShort((short) packet.fragIdx());
        buf.putShort((short) packet.totalFrags());
        buf.putInt(payload.length);
        buf.put(payload);

        CRC32 crc = new CRC32();
        crc.update(buf.array(), 0, HEADER_BYTES + payload.length);
        buf.putInt((int) crc.getValue());
        return buf.array();
    }

    public static MulticastPacket decode(byte[] datagram, int length) {
        if (datagram == null || length < HEADER_BYTES + TRAILER_BYTES
                || length > HEADER_BYTES + MAX_PAYLOAD_BYTES + TRAILER_BYTES || length > datagram.length) {
            throw new ProtocolException("Invalid multicast packet length: " + length);
        }
        int bodyEnd = length - TRAILER_BYTES;
        CRC32 crc = new CRC32();
        crc.update(datagram, 0, bodyEnd);
        ByteBuffer buf = ByteBuffer.wrap(datagram, 0, length);
        if ((int) crc.getValue() != buf.getInt(bodyEnd)) {
            throw new ProtocolException("Multicast CRC32 mismatch");
        }
        short magic = buf.getShort();
        if (magic != MAGIC) {
            throw new ProtocolException("Invalid multicast magic");
        }
        byte version = buf.get();
        if (version != VERSION) {
            throw new ProtocolException("Unsupported multicast version: " + version);
        }
        MulticastType type = MulticastType.fromCode(buf.get());
        int roomId = buf.getInt();
        int presenterId = buf.getInt();
        int msgOrSlideId = buf.getInt();
        int fragIdx = Short.toUnsignedInt(buf.getShort());
        int totalFrags = Short.toUnsignedInt(buf.getShort());
        int declaredLen = buf.getInt();

        if (declaredLen < 0 || declaredLen != (bodyEnd - HEADER_BYTES)
                || totalFrags <= 0 || totalFrags > MAX_TOTAL_FRAGS || fragIdx >= totalFrags) {
            throw new ProtocolException("Corrupt multicast header lengths");
        }
        byte[] payload = new byte[declaredLen];
        buf.get(payload);
        return new MulticastPacket(type, roomId, presenterId, msgOrSlideId, fragIdx, totalFrags, payload);
    }

    public enum MulticastType {
        ANNOUNCE((byte) 1),
        SLIDE_META((byte) 2),
        SLIDE_FRAG((byte) 3),
        HEARTBEAT((byte) 4),
        END((byte) 5);

        private final byte code;

        MulticastType(byte code) {
            this.code = code;
        }

        public byte code() {
            return code;
        }

        public static MulticastType fromCode(byte code) {
            for (MulticastType t : values()) {
                if (t.code == code) {
                    return t;
                }
            }
            throw new ProtocolException("Unknown MulticastType: " + code);
        }
    }

    public record MulticastPacket(
            MulticastType type,
            int roomId,
            int presenterId,
            int msgOrSlideId,
            int fragIdx,
            int totalFrags,
            byte[] payload
    ) {
        public MulticastPacket {
            payload = payload == null ? new byte[0] : Arrays.copyOf(payload, payload.length);
        }
    }
}
