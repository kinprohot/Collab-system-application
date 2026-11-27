package com.collab.client;

import com.collab.client.net.multicast.MulticastNetworkSelector;
import com.collab.client.net.rmi.QuizRmiClientAdapter;
import com.collab.client.net.tcp.TcpClientAdapter;
import com.collab.client.ui.util.ThemeService;
import com.collab.common.protocol.tcp.MessageType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.NetworkInterface;
import java.rmi.RemoteException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MulticastAndUiUtilsTest {

    @Test
    void multicastNetworkSelector_supportsLoopbackAutoAndExplicit() throws Exception {
        NetworkInterface lo = MulticastNetworkSelector.select("loopback");
        assertThat(lo).isNotNull();
        assertThat(lo.isLoopback()).isTrue();

        NetworkInterface byIp = MulticastNetworkSelector.select("127.0.0.1");
        assertThat(byIp).isNotNull();

        NetworkInterface byName = MulticastNetworkSelector.select(lo.getName());
        assertThat(byName).isNotNull();

        NetworkInterface unknown = MulticastNetworkSelector.select("nonexistent-nic-xyz");
        assertThat(unknown).isNotNull();

        NetworkInterface auto = MulticastNetworkSelector.select("auto");
        assertThat(auto).isNotNull();
        assertThat(MulticastNetworkSelector.select(null)).isNotNull();
    }

    @Test
    void tcpClientAndQuizRmiAdapters_handleDisconnectedAndUnboundErrors() {
        try (TcpClientAdapter tcp = new TcpClientAdapter()) {
            assertThat(tcp.isConnected()).isFalse();
            tcp.setSessionToken(null);
            assertThat(tcp.getSessionToken()).isEmpty();
            assertThatThrownBy(() -> tcp.connect("127.0.0.1", 1))
                    .isInstanceOf(IOException.class);
            assertThatThrownBy(() -> tcp.sendOneWay(MessageType.HEARTBEAT_PING, null))
                    .isInstanceOf(IOException.class);
            assertThatThrownBy(() -> tcp.sendRequest(MessageType.ROOM_LIST_REQ, null).get())
                    .hasCauseInstanceOf(IOException.class);
        }

        QuizRmiClientAdapter rmi = new QuizRmiClientAdapter("127.0.0.1", 1);
        assertThatThrownBy(() -> rmi.listActiveQuizzes("tok", 1L))
                .isInstanceOf(RemoteException.class);
        rmi.resetConnection();
    }

    @Test
    void themeService_persistsPreferencesAndSafelyHandlesNullDialogs() {
        ThemeService ts = new ThemeService();
        boolean origDark = ts.isDarkMode();
        boolean origMotion = ts.isReducedMotion();
        try {
            ts.setReducedMotion(true);
            assertThat(ts.isReducedMotion()).isTrue();
            ts.setReducedMotion(false);
            assertThat(ts.isReducedMotion()).isFalse();

            ts.styleDialog(null);
            ThemeService.stylePaneWithCurrentTheme(null, true);
        } finally {
            ts.setReducedMotion(origMotion);
            if (ts.isDarkMode() != origDark) {
                // Preferences preserved without needing FX toolkit initialization
                ThemeService.stylePaneWithCurrentTheme(null, origDark);
            }
        }
    }
}
