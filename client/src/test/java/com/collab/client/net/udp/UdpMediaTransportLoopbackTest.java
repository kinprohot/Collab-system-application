package com.collab.client.net.udp;

import org.junit.jupiter.api.Test;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class UdpMediaTransportLoopbackTest {

    @Test
    void udpVoiceAndScreenTransport_deliversSyntheticFramesOverLoopback() throws Exception {
        byte[] syntheticJpeg = new byte[2800];
        syntheticJpeg[0] = (byte) 0xFF;
        syntheticJpeg[1] = (byte) 0xD8;
        for (int i = 2; i < syntheticJpeg.length - 2; i++) {
            syntheticJpeg[i] = (byte) (i & 0x7F);
        }
        syntheticJpeg[syntheticJpeg.length - 2] = (byte) 0xFF;
        syntheticJpeg[syntheticJpeg.length - 1] = (byte) 0xD9;

        CountDownLatch voiceLatch = new CountDownLatch(1);
        CountDownLatch screenLatch = new CountDownLatch(1);
        AtomicReference<byte[]> receivedVoice = new AtomicReference<>();
        AtomicReference<byte[]> receivedScreen = new AtomicReference<>();

        try (UdpMediaTransport sender = new UdpMediaTransport();
             UdpMediaTransport receiver = new UdpMediaTransport()) {

            receiver.startReceivers(
                    pcm -> {
                        receivedVoice.set(pcm);
                        voiceLatch.countDown();
                    },
                    jpeg -> {
                        receivedScreen.set(jpeg);
                        screenLatch.countDown();
                    });

            sender.sendKeepAlive("127.0.0.1", receiver.getVoicePort(), receiver.getScreenPort());
            // Send malformed datagram to confirm loops tolerate bad packets safely
            try (DatagramSocket rogue = new DatagramSocket()) {
                byte[] garbage = new byte[]{1, 2, 3};
                rogue.send(new DatagramPacket(garbage, garbage.length,
                        InetAddress.getLoopbackAddress(), receiver.getVoicePort()));
                rogue.send(new DatagramPacket(garbage, garbage.length,
                        InetAddress.getLoopbackAddress(), receiver.getScreenPort()));
            }

            byte[] pcm = new byte[JavaxSoundAudioIO.FRAME_BYTES];
            pcm[0] = 42;
            for (int i = 0; i < 4; i++) {
                sender.sendVoiceFrame("127.0.0.1", receiver.getVoicePort(), 1, pcm);
            }
            sender.sendScreenFrame("127.0.0.1", receiver.getScreenPort(), 1, syntheticJpeg);

            assertThat(voiceLatch.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(screenLatch.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(receivedVoice.get()).hasSize(JavaxSoundAudioIO.FRAME_BYTES);
            assertThat(receivedScreen.get()).isEqualTo(syntheticJpeg);
            assertThat(receiver.getJitterBuffer()).isNotNull();

            // Verify peer source IP filtering + resetPlaybackState()
            receiver.setExpectedPeerAddress("192.0.2.1");
            CountDownLatch droppedVoiceLatch = new CountDownLatch(1);
            receiver.startReceivers(
                    pcmDropped -> droppedVoiceLatch.countDown(),
                    jpeg -> {});
            sender.sendVoiceFrame("127.0.0.1", receiver.getVoicePort(), 1, pcm);
            assertThat(droppedVoiceLatch.await(150, TimeUnit.MILLISECONDS)).isFalse();

            receiver.setExpectedPeerAddress("");
            receiver.resetPlaybackState();
            assertThat(receiver.getJitterBuffer().size()).isZero();
        }
    }
}
