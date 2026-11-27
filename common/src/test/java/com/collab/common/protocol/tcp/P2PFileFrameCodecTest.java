package com.collab.common.protocol.tcp;

import com.collab.common.exception.ProtocolException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class P2PFileFrameCodecTest {

    @Test
    void writeAndReadFrame_roundTripsChunkWithOffset() throws IOException {
        byte[] data = "chunk-payload-bytes".getBytes(StandardCharsets.UTF_8);
        P2PFileFrameCodec.P2PFileFrame frame = new P2PFileFrameCodec.P2PFileFrame(
                P2PFileFrameCodec.P2PFileOp.DATA, 65536L, data);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        P2PFileFrameCodec.writeFrame(new DataOutputStream(baos), frame);

        P2PFileFrameCodec.P2PFileFrame decoded = P2PFileFrameCodec.readFrame(
                new DataInputStream(new ByteArrayInputStream(baos.toByteArray())));

        assertThat(decoded.op()).isEqualTo(P2PFileFrameCodec.P2PFileOp.DATA);
        assertThat(decoded.offset()).isEqualTo(65536L);
        assertThat(decoded.payload()).isEqualTo(data);
    }

    @Test
    void readFrame_rejectsOversizedChunk() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(baos);
        dos.writeByte(P2PFileFrameCodec.P2PFileOp.DATA.code());
        dos.writeInt(P2PFileFrameCodec.MAX_CHUNK_BYTES + 1);
        dos.writeLong(0L);

        assertThatThrownBy(() -> P2PFileFrameCodec.readFrame(
                new DataInputStream(new ByteArrayInputStream(baos.toByteArray()))))
                .isInstanceOf(ProtocolException.class);
    }
}
