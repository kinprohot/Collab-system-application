package com.collab.common.protocol.udp;

import com.collab.common.exception.ProtocolException;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Binary codec for P2P UDP audio packets (20-byte header + <= 1280B PCM payload).
 */
public final class VoicePacketCodec {

    public static final short MAGIC = 0x4356; // "CV"
    public static final byte VERSION = 1;
    public static final int HEADER_BYTES = 20;
    public static final int MAX_PCM_BYTES = 1280;
    public static final int FLAG_SILENCE = 0x01;
    public static final int FLAG_KEEPALIVE = 0x02;

    private VoicePacketCodec() {
    }

    public static byte[] encode(VoicePacket packet) {
        byte[] pcm = packet.pcmData() == null ? new byte[0] : packet.pcmData();
        if (pcm.length > MAX_PCM_BYTES) {
            throw new ProtocolException("Voice PCM payload exceeds " + MAX_PCM_BYTES);
        }
        ByteBuffer buf = ByteBuffer.allocate(HEADER_BYTES + pcm.length);
        buf.putShort(MAGIC);
        buf.put((byte) ((VERSION << 4) | (packet.flags() & 0x0F)));
        buf.put((byte) packet.codec());
        buf.putInt(packet.streamId());
        buf.putInt((int) packet.seqNum());
        buf.putLong(packet.timestampUs());
        buf.put(pcm);
        return buf.array();
    }

    public static VoicePacket decode(byte[] datagram, int length) {
        if (datagram == null || length < HEADER_BYTES || length > HEADER_BYTES + MAX_PCM_BYTES || length > datagram.length) {
            throw new ProtocolException("Invalid voice UDP datagram length: " + length);
        }
        ByteBuffer buf = ByteBuffer.wrap(datagram, 0, length);
        short magic = buf.getShort();
        if (magic != MAGIC) {
            throw new ProtocolException("Invalid voice packet magic");
        }
        int verFlags = buf.get() & 0xFF;
        int version = (verFlags >>> 4) & 0x0F;
        if (version != VERSION) {
            throw new ProtocolException("Unsupported voice version: " + version);
        }
        int flags = verFlags & 0x0F;
        int codec = buf.get() & 0xFF;
        int streamId = buf.getInt();
        long seqNum = Integer.toUnsignedLong(buf.getInt());
        long timestampUs = buf.getLong();
        byte[] pcm = new byte[length - HEADER_BYTES];
        buf.get(pcm);
        return new VoicePacket(flags, codec, streamId, seqNum, timestampUs, pcm);
    }

    public record VoicePacket(
            int flags,
            int codec,
            int streamId,
            long seqNum,
            long timestampUs,
            byte[] pcmData
    ) {
        public VoicePacket {
            pcmData = pcmData == null ? new byte[0] : Arrays.copyOf(pcmData, pcmData.length);
        }
    }
}
