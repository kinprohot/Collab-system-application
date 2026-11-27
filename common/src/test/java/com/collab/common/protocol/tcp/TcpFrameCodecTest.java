package com.collab.common.protocol.tcp;

import com.collab.common.exception.ProtocolException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TcpFrameCodecTest {

    @Test
    void roundTrip_handlesSingleByteFragmentedStream() throws IOException {
        PacketEnvelope original = new PacketEnvelope(
                1,
                MessageType.CHAT_SEND_REQ,
                "req-42",
                1700000000000L,
                "tok-abc",
                "{\"roomId\":1,\"content\":\"Xin chào\"}"
        );

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        TcpFrameCodec.writeFrame(new DataOutputStream(baos), original);
        byte[] wire = baos.toByteArray();

        // Simulate TCP fragmentation where every read() returns at most 1 byte
        InputStream oneByteAtATime = new FilterInputStream(new ByteArrayInputStream(wire)) {
            @Override
            public int read(byte[] b, int off, int len) throws IOException {
                int one = super.read();
                if (one == -1) {
                    return -1;
                }
                b[off] = (byte) one;
                return 1;
            }
        };

        PacketEnvelope decoded = TcpFrameCodec.readFrame(new DataInputStream(oneByteAtATime));
        assertThat(decoded).isEqualTo(original);
    }

    @Test
    void readFrame_rejectsInvalidMagicBeforeAllocation() {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        try {
            dos.writeShort(0xDEAD);
            dos.writeByte(1);
            dos.writeByte(1);
            dos.writeInt(32);
        } catch (IOException ignored) {
        }

        assertThatThrownBy(() -> TcpFrameCodec.readFrame(
                new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))))
                .isInstanceOf(ProtocolException.class);
    }

    @Test
    void readFrame_rejectsOversizedLengthWithoutOom() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeShort(TcpFrameCodec.MAGIC);
        dos.writeByte(TcpFrameCodec.VERSION);
        dos.writeByte(0);
        dos.writeInt(Integer.MAX_VALUE); // 2 GB spoofed header

        assertThatThrownBy(() -> TcpFrameCodec.readFrame(
                new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))))
                .isInstanceOf(ProtocolException.class)
                .hasMessageContaining("exceeds");
    }
}
