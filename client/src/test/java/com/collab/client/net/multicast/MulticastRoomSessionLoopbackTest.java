package com.collab.client.net.multicast;

import com.collab.common.protocol.udp.RoomMulticastMapper;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MulticastRoomSessionLoopbackTest {

    @Test
    void multicastBroadcast_deliversAnnouncementsAndSlidesAndDeduplicates() throws Exception {
        NetworkInterface loopback = NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress());
        String groupIp = RoomMulticastMapper.multicastIpForRoom(99L);
        int port;
        try (java.net.ServerSocket ss = new java.net.ServerSocket(0)) {
            port = ss.getLocalPort();
        }

        List<String> listener1Msgs = new CopyOnWriteArrayList<>();
        List<String> listener2Msgs = new CopyOnWriteArrayList<>();
        CountDownLatch latch = new CountDownLatch(2);
        CountDownLatch slideLatch = new CountDownLatch(2);
        AtomicReference<byte[]> slide1 = new AtomicReference<>();
        AtomicReference<byte[]> slide2 = new AtomicReference<>();

        try (MulticastRoomSession listener1 = new MulticastRoomSession(99, groupIp, port, loopback);
             MulticastRoomSession listener2 = new MulticastRoomSession(99, groupIp, port, loopback);
             MulticastRoomSession presenter = new MulticastRoomSession(99, groupIp, port, loopback)) {

            listener1.setListener(new MulticastRoomSession.MulticastListener() {
                @Override
                public void onAnnouncement(int presenterId, String message) {
                    listener1Msgs.add(message);
                    latch.countDown();
                }

                @Override
                public void onSlideReceived(int presenterId, byte[] imageBytes) {
                    slide1.set(imageBytes);
                    slideLatch.countDown();
                }
            });
            listener2.setListener(new MulticastRoomSession.MulticastListener() {
                @Override
                public void onAnnouncement(int presenterId, String message) {
                    listener2Msgs.add(message);
                    latch.countDown();
                }

                @Override
                public void onSlideReceived(int presenterId, byte[] imageBytes) {
                    slide2.set(imageBytes);
                    slideLatch.countDown();
                }
            });

            listener1.startListening();
            listener2.startListening();
            Thread.sleep(100);

            presenter.sendAnnouncement(10, "Welcome to Distributed Lecture!");
            assertThat(latch.await(3, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(100); // allow duplicate retransmission arrival to verify dedup

            assertThat(listener1Msgs).containsExactly("Welcome to Distributed Lecture!");
            assertThat(listener2Msgs).containsExactly("Welcome to Distributed Lecture!");

            // Multi-fragment slide image delivery
            byte[] slideBytes = new byte[2800];
            new Random(7).nextBytes(slideBytes);
            presenter.sendSlideImage(10, slideBytes);
            assertThat(slideLatch.await(3, TimeUnit.SECONDS)).isTrue();
            assertThat(slide1.get()).isEqualTo(slideBytes);
            assertThat(slide2.get()).isEqualTo(slideBytes);

            assertThat(presenter.getNetworkInterface()).isEqualTo(loopback);
            presenter.sendAnnouncement(10, "A".repeat(2000)); // truncated safely to MAX_PAYLOAD_BYTES
            assertThatThrownBy(() -> presenter.sendSlideImage(10, new byte[400 * 1024]))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        MulticastRoomSession closedCheck = new MulticastRoomSession(99, groupIp, port, loopback);
        closedCheck.close();
        closedCheck.close(); // idempotent close

        MulticastRoomSession.MulticastListener noop = new MulticastRoomSession.MulticastListener() {};
        noop.onAnnouncement(1, "a");
        noop.onSlideReceived(1, new byte[0]);
        noop.onPresentationEnded(1);

        // Expected presenter filtering + invalid non-multicast address check
        try (MulticastRoomSession filtered = new MulticastRoomSession(99, groupIp, port, loopback);
             MulticastRoomSession sender = new MulticastRoomSession(99, groupIp, port, loopback)) {
            List<String> accepted = new CopyOnWriteArrayList<>();
            CountDownLatch acceptLatch = new CountDownLatch(1);
            filtered.setExpectedPresenterId(42);
            filtered.setListener(new MulticastRoomSession.MulticastListener() {
                @Override
                public void onAnnouncement(int presenterId, String message) {
                    accepted.add(presenterId + ":" + message);
                    acceptLatch.countDown();
                }
            });
            filtered.startListening();
            Thread.sleep(80);
            sender.sendAnnouncement(99, "Spoofed");
            sender.sendAnnouncement(42, "Authentic");
            assertThat(acceptLatch.await(3, TimeUnit.SECONDS)).isTrue();
            Thread.sleep(60);
            assertThat(accepted).containsExactly("42:Authentic");
        }

        assertThatThrownBy(() -> new MulticastRoomSession(99, "127.0.0.1", port, loopback))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
