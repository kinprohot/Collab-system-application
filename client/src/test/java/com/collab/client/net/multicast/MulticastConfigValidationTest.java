package com.collab.client.net.multicast;

import com.collab.common.config.AppConfig;
import com.collab.common.protocol.udp.RoomMulticastMapper;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@code MULTICAST_TTL} and {@code MULTICAST_INTERFACE} configuration
 * reading, validation, and socket option wiring in {@link MulticastRoomSession}
 * and {@link MulticastNetworkSelector}.
 */
class MulticastConfigValidationTest {

    private static int findFreePort() throws Exception {
        try (ServerSocket ss = new ServerSocket(0)) {
            return ss.getLocalPort();
        }
    }

    @Test
    void resolveTtl_readsDefaultAndValidBoundaries() {
        assertThat(MulticastRoomSession.resolveTtl(null)).isEqualTo(1);
        assertThat(MulticastRoomSession.resolveTtl(new AppConfig(Map.of()))).isEqualTo(1);
        assertThat(MulticastRoomSession.resolveTtl(new AppConfig(Map.of("MULTICAST_TTL", "1")))).isEqualTo(1);
        assertThat(MulticastRoomSession.resolveTtl(new AppConfig(Map.of("MULTICAST_TTL", "8")))).isEqualTo(8);
        assertThat(MulticastRoomSession.resolveTtl(new AppConfig(Map.of("MULTICAST_TTL", "255")))).isEqualTo(255);
    }

    @Test
    void resolveTtl_rejectsOutOfRangeOrMalformedValues() {
        assertThatThrownBy(() -> MulticastRoomSession.resolveTtl(new AppConfig(Map.of("MULTICAST_TTL", "0"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MULTICAST_TTL");
        assertThatThrownBy(() -> MulticastRoomSession.resolveTtl(new AppConfig(Map.of("MULTICAST_TTL", "-5"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MULTICAST_TTL");
        assertThatThrownBy(() -> MulticastRoomSession.resolveTtl(new AppConfig(Map.of("MULTICAST_TTL", "256"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MULTICAST_TTL");
        assertThatThrownBy(() -> MulticastRoomSession.resolveTtl(new AppConfig(Map.of("MULTICAST_TTL", "abc"))))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MULTICAST_TTL");
    }

    @Test
    void constructor_rejectsOutOfRangeTtl() throws Exception {
        NetworkInterface lo = NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress());
        String groupIp = RoomMulticastMapper.multicastIpForRoom(1L);
        int port0 = findFreePort();
        assertThatThrownBy(() -> new MulticastRoomSession(1, groupIp, port0, lo, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MULTICAST_TTL");

        int port256 = findFreePort();
        assertThatThrownBy(() -> new MulticastRoomSession(2, groupIp, port256, lo, 256))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("MULTICAST_TTL");
    }

    @Test
    void fromConfig_appliesConfiguredTtlAndNetworkInterfaceOnSocket() throws Exception {
        NetworkInterface lo = NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress());
        String groupIp = RoomMulticastMapper.multicastIpForRoom(3L);
        int port = findFreePort();
        AppConfig cfg = new AppConfig(Map.of(
                "MULTICAST_INTERFACE", "loopback",
                "MULTICAST_TTL", "8"
        ));

        try (MulticastRoomSession session = MulticastRoomSession.fromConfig(3, groupIp, port, cfg)) {
            assertThat(session.getNetworkInterface()).isEqualTo(lo);
            assertThat(session.getTimeToLive()).isEqualTo(8);
        }

        int defaultPort = findFreePort();
        try (MulticastRoomSession defaultSession = MulticastRoomSession.fromConfig(
                3, groupIp, defaultPort, new AppConfig(Map.of("MULTICAST_INTERFACE", "127.0.0.1")))) {
            assertThat(defaultSession.getNetworkInterface()).isEqualTo(lo);
            assertThat(defaultSession.getTimeToLive()).isEqualTo(1);
        }

        assertThatThrownBy(() -> MulticastRoomSession.fromConfig(3, groupIp, findFreePort(), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noArgTtlConstructor_defaultsToTtl1() throws Exception {
        NetworkInterface lo = NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress());
        String groupIp = RoomMulticastMapper.multicastIpForRoom(5L);
        int port = findFreePort();
        try (MulticastRoomSession session = new MulticastRoomSession(5, groupIp, port, lo)) {
            assertThat(session.getNetworkInterface()).isEqualTo(lo);
            assertThat(session.getTimeToLive()).isEqualTo(1);
        }
    }

    @Test
    void multicastInterface_configReadingAndSelection() throws Exception {
        AppConfig defaults = new AppConfig(Map.of());
        assertThat(defaults.getString("MULTICAST_INTERFACE", "auto")).isEqualTo("auto");

        AppConfig explicit = new AppConfig(Map.of("MULTICAST_INTERFACE", "127.0.0.1"));
        NetworkInterface lo = MulticastNetworkSelector.select(explicit.getString("MULTICAST_INTERFACE", "auto"));
        assertThat(lo).isEqualTo(NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress()));
        assertThat(MulticastNetworkSelector.select("auto")).isNotNull();
    }
}
