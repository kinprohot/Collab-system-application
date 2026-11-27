package com.collab.common.protocol.tcp;

import com.collab.common.exception.ProtocolException;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Length-prefixed binary framing for TCP control/chat messages:
 * {@code [2B magic 0x434C][1B version][1B flags][4B int32 length][UTF-8 JSON PacketEnvelope]}.
 */
public final class TcpFrameCodec {

    public static final short MAGIC = 0x434C; // "CL"
    public static final byte VERSION = 1;
    public static final int MAX_FRAME_BYTES = 1_048_576; // 1 MiB strict bound

    private TcpFrameCodec() {
    }

    public static void writeFrame(DataOutput out, PacketEnvelope envelope) throws IOException {
        byte[] jsonBytes = JsonCodec.toJson(envelope).getBytes(StandardCharsets.UTF_8);
        if (jsonBytes.length > MAX_FRAME_BYTES) {
            throw new ProtocolException("Outbound frame exceeds MAX_FRAME_BYTES: " + jsonBytes.length);
        }
        out.writeShort(MAGIC);
        out.writeByte(VERSION);
        out.writeByte(0); // reserved flags
        out.writeInt(jsonBytes.length);
        out.write(jsonBytes);
    }

    public static PacketEnvelope readFrame(DataInput in) throws IOException {
        short magic;
        try {
            magic = in.readShort();
        } catch (EOFException eof) {
            throw eof;
        }
        if (magic != MAGIC) {
            throw new ProtocolException("Invalid TCP frame magic: 0x" + Integer.toHexString(magic & 0xFFFF));
        }
        byte version = in.readByte();
        if (version != VERSION) {
            throw new ProtocolException("Unsupported TCP frame version: " + version);
        }
        in.readByte(); // flags reserved
        int length = in.readInt();
        if (length <= 0 || length > MAX_FRAME_BYTES) {
            throw new ProtocolException("Frame length exceeds bounds (" + MAX_FRAME_BYTES + "): " + length);
        }
        byte[] payload = new byte[length];
        in.readFully(payload);
        return JsonCodec.fromJson(new String(payload, StandardCharsets.UTF_8), PacketEnvelope.class);
    }
}
