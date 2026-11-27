package com.collab.client.net.udp;

import com.collab.common.protocol.udp.ScreenChunkCodec;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JitterBufferAndScreenReassemblerTest {

    @Test
    void jitterBuffer_reordersPacketsAndFillsLossWithSilence() {
        assertThatThrownBy(() -> new JitterBuffer(0, 10, 640)).isInstanceOf(IllegalArgumentException.class);

        JitterBuffer buffer = new JitterBuffer(3, 4, 640);
        byte[] f1 = filled(640, (byte) 1);
        byte[] f2 = filled(640, (byte) 2);
        byte[] f3 = filled(640, (byte) 3);
        byte[] f5 = filled(640, (byte) 5);

        buffer.offer(1L, null);
        // Out-of-order arrival + missing seq 4
        buffer.offer(1L, f1);
        buffer.offer(3L, f3);
        assertThat(buffer.poll()).isNull(); // still buffering up to target=3

        buffer.offer(2L, f2);
        assertThat(buffer.poll()).isEqualTo(f1);
        assertThat(buffer.poll()).isEqualTo(f2);
        assertThat(buffer.poll()).isEqualTo(f3);

        buffer.offer(5L, f5);
        // Late packet 0 must be ignored
        buffer.offer(0L, filled(640, (byte) 9));

        byte[] plcSilence = buffer.poll(); // seq 4 lost -> silence PLC frame
        assertThat(plcSilence).hasSize(640);
        assertThat(plcSilence).containsOnly((byte) 0);
        assertThat(buffer.poll()).isEqualTo(f5);
        assertThat(buffer.poll()).containsOnly((byte) 0); // drained empty triggers silence + resets primed

        // Overflow eviction
        for (long i = 10; i < 16; i++) {
            buffer.offer(i, filled(640, (byte) i));
        }
        assertThat(buffer.size()).isEqualTo(4);
        buffer.reset();
        assertThat(buffer.size()).isZero();
    }

    @Test
    void screenReassembler_reassemblesShuffledJpegAndDropsIncompleteOldFrames() {
        ScreenFrameReassembler reassembler = new ScreenFrameReassembler(2, 200L);

        // Build synthetic valid JPEG markers FFD8 ... FFD9 (3000 bytes -> 3 fragments of 1000B)
        byte[] jpeg = new byte[3000];
        jpeg[0] = (byte) 0xFF;
        jpeg[1] = (byte) 0xD8;
        for (int i = 2; i < 2998; i++) {
            jpeg[i] = (byte) (i % 120);
        }
        jpeg[2998] = (byte) 0xFF;
        jpeg[2999] = (byte) 0xD9;

        var fragsFrame1 = ScreenFrameReassembler.fragment(1, 1L, 1000L, jpeg, 1000);
        assertThat(fragsFrame1).hasSize(3);

        // Deliver out of order: 2, 0, 1
        assertThat(reassembler.accept(null, 1004L)).isEmpty();
        assertThat(reassembler.accept(fragsFrame1.get(2), 1005L)).isEmpty();
        assertThat(reassembler.accept(fragsFrame1.get(0), 1006L)).isEmpty();
        var completed1 = reassembler.accept(fragsFrame1.get(1), 1007L);
        assertThat(completed1).isPresent();
        assertThat(completed1.get()).isEqualTo(jpeg);

        // Frame 2 loses fragment 1, then Frame 3 arrives and completes -> Frame 2 dropped, Frame 3 returned
        var fragsFrame2 = ScreenFrameReassembler.fragment(1, 2L, 1020L, jpeg, 1000);
        reassembler.accept(fragsFrame2.get(0), 1021L);
        var fragsFrame3 = ScreenFrameReassembler.fragment(1, 3L, 1040L, jpeg, 1000);
        reassembler.accept(fragsFrame3.get(0), 1041L);
        reassembler.accept(fragsFrame3.get(1), 1042L);
        var completed3 = reassembler.accept(fragsFrame3.get(2), 1043L);
        assertThat(completed3).contains(jpeg);

        // Late fragment for already-superseded Frame 2 must be ignored
        assertThat(reassembler.accept(fragsFrame2.get(1), 1050L)).isEmpty();

        // Corrupt non-JPEG markers rejected even when all fragments arrive
        List<ScreenChunkCodec.ScreenChunkPacket> badJpegFrags = ScreenFrameReassembler.fragment(
                1, 4L, 1060L, new byte[]{0x00, 0x01, 0x02, 0x03}, 512);
        assertThat(reassembler.accept(badJpegFrags.get(0), 1061L)).isEmpty();

        // Pending capacity & TTL eviction
        var f5 = ScreenFrameReassembler.fragment(1, 5L, 1070L, jpeg, 1000);
        var f6 = ScreenFrameReassembler.fragment(1, 6L, 1071L, jpeg, 1000);
        var f7 = ScreenFrameReassembler.fragment(1, 7L, 1072L, jpeg, 1000);
        reassembler.accept(f5.get(0), 1070L);
        reassembler.accept(f6.get(0), 1071L);
        reassembler.accept(f7.get(0), 1072L);
        assertThat(reassembler.accept(f7.get(1), 2000L)).isEmpty();

        ScreenFrameReassembler defaultReassembler = new ScreenFrameReassembler();
        assertThat(defaultReassembler.accept(fragsFrame1.get(0), 1L)).isEmpty();
        defaultReassembler.reset();
        // Huge forward frameId jump (+20_000 in <5s) rejected safely
        var extremeJump = ScreenFrameReassembler.fragment(1, 20_001L, 1085L, jpeg, 1000);
        assertThat(defaultReassembler.accept(extremeJump.get(0), 1086L)).isEmpty();
        assertThatThrownBy(() -> ScreenFrameReassembler.fragment(1, 8L, 1080L, new byte[400 * 1024], 512))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static byte[] filled(int size, byte val) {
        byte[] b = new byte[size];
        java.util.Arrays.fill(b, val);
        return b;
    }
}
