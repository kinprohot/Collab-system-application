package com.collab.common.protocol.udp;

import com.collab.common.exception.ProtocolException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UdpPacketCodecsTest {

    @Test
    void voicePacketCodec_roundTrip() {
        byte[] pcm = new byte[640];
        for (int i = 0; i < pcm.length; i++) {
            pcm[i] = (byte) (i & 0x7F);
        }
        VoicePacketCodec.VoicePacket pkt = new VoicePacketCodec.VoicePacket(0, 1, 1001, 42L, 987654321L, pcm);
        byte[] wire = VoicePacketCodec.encode(pkt);
        assertThat(wire.length).isLessThanOrEqualTo(1300);

        VoicePacketCodec.VoicePacket decoded = VoicePacketCodec.decode(wire, wire.length);
        assertThat(decoded.streamId()).isEqualTo(1001);
        assertThat(decoded.seqNum()).isEqualTo(42L);
        assertThat(decoded.timestampUs()).isEqualTo(987654321L);
        assertThat(decoded.pcmData()).isEqualTo(pcm);
    }

    @Test
    void screenChunkCodec_detectsCorruptedCrc32() {
        byte[] jpegFrag = new byte[]{0x01, 0x02, 0x03, 0x04, 0x05};
        ScreenChunkCodec.ScreenChunkPacket pkt = new ScreenChunkCodec.ScreenChunkPacket(
                1, 77, 12L, 0, 3, 1700000000L, jpegFrag);
        byte[] wire = ScreenChunkCodec.encode(pkt);
        assertThat(ScreenChunkCodec.decode(wire, wire.length).frameId()).isEqualTo(12L);

        wire[wire.length - 1] ^= 0x55; // flip bit in payload
        assertThatThrownBy(() -> ScreenChunkCodec.decode(wire, wire.length))
                .isInstanceOf(ProtocolException.class);
    }

    @Test
    void multicastPacketCodec_roundTripAndRejectsTruncated() {
        byte[] msg = "Hello Multicast Room!".getBytes(StandardCharsets.UTF_8);
        MulticastPacketCodec.MulticastPacket pkt = new MulticastPacketCodec.MulticastPacket(
                MulticastPacketCodec.MulticastType.ANNOUNCE, 5, 9, 101, 0, 1, msg);
        byte[] wire = MulticastPacketCodec.encode(pkt);
        MulticastPacketCodec.MulticastPacket decoded = MulticastPacketCodec.decode(wire, wire.length);

        assertThat(decoded.type()).isEqualTo(MulticastPacketCodec.MulticastType.ANNOUNCE);
        assertThat(decoded.roomId()).isEqualTo(5);
        assertThat(decoded.msgOrSlideId()).isEqualTo(101);
        assertThat(decoded.payload()).isEqualTo(msg);

        assertThatThrownBy(() -> MulticastPacketCodec.decode(wire, 10))
                .isInstanceOf(ProtocolException.class);
    }

    @Test
    void roomMulticastMapper_generatesValidClassDAddresses() {
        String ip1 = RoomMulticastMapper.multicastIpForRoom(1);
        String ip254 = RoomMulticastMapper.multicastIpForRoom(254);
        String ip255 = RoomMulticastMapper.multicastIpForRoom(255);

        assertThat(ip1).isEqualTo("230.0.0.1");
        assertThat(ip254).isEqualTo("230.0.0.254");
        assertThat(ip255).isEqualTo("230.0.1.1");
        assertThat(RoomMulticastMapper.multicastPortForRoom(1)).isEqualTo(5501);
    }
}
