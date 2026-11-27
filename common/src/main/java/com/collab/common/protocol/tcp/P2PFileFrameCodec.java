package com.collab.common.protocol.tcp;

import com.collab.common.exception.ProtocolException;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;

/**
 * Binary chunk frame codec for direct P2P TCP file transfers:
 * {@code [1B op][4B length][8B offset][length B payload]}.
 */
public final class P2PFileFrameCodec {

    public static final int MAX_CHUNK_BYTES = 65_536;

    private P2PFileFrameCodec() {
    }

    public static void writeFrame(DataOutput out, P2PFileFrame frame) throws IOException {
        byte[] payload = frame.payload() == null ? new byte[0] : frame.payload();
        if (payload.length > MAX_CHUNK_BYTES) {
            throw new ProtocolException("P2P chunk exceeds max size: " + payload.length);
        }
        out.writeByte(frame.op().code());
        out.writeInt(payload.length);
        out.writeLong(frame.offset());
        if (payload.length > 0) {
            out.write(payload);
        }
    }

    public static P2PFileFrame readFrame(DataInput in) throws IOException {
        byte opCode = in.readByte();
        P2PFileOp op = P2PFileOp.fromCode(opCode);
        int length = in.readInt();
        if (length < 0 || length > MAX_CHUNK_BYTES) {
            throw new ProtocolException("Invalid P2P chunk length: " + length);
        }
        long offset = in.readLong();
        if (offset < 0) {
            throw new ProtocolException("Negative P2P file offset: " + offset);
        }
        byte[] payload = new byte[length];
        if (length > 0) {
            in.readFully(payload);
        }
        return new P2PFileFrame(op, offset, payload);
    }

    public enum P2PFileOp {
        PULL_REQ((byte) 1),
        DATA((byte) 2),
        EOF((byte) 3),
        CANCEL((byte) 4),
        ERROR((byte) 5);

        private final byte code;

        P2PFileOp(byte code) {
            this.code = code;
        }

        public byte code() {
            return code;
        }

        public static P2PFileOp fromCode(byte code) {
            for (P2PFileOp op : values()) {
                if (op.code == code) {
                    return op;
                }
            }
            throw new ProtocolException("Unknown P2PFileOp: " + code);
        }
    }

    public record P2PFileFrame(P2PFileOp op, long offset, byte[] payload) {
        public P2PFileFrame {
            payload = payload == null ? new byte[0] : Arrays.copyOf(payload, payload.length);
        }
    }
}
