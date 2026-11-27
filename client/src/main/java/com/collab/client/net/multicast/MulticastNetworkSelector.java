package com.collab.client.net.multicast;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.Collections;
import java.util.Enumeration;

/**
 * Selects an IPv4 multicast-capable interface, skipping disconnected APIPA (169.254.x.x) adapters on Windows.
 */
public final class MulticastNetworkSelector {

    private MulticastNetworkSelector() {
    }

    public static NetworkInterface select(String preference) throws SocketException {
        String pref = preference == null ? "auto" : preference.trim();
        if ("loopback".equalsIgnoreCase(pref) || "127.0.0.1".equals(pref)) {
            NetworkInterface lo = NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress());
            if (lo != null) {
                return lo;
            }
        }

        if (!"auto".equalsIgnoreCase(pref) && !pref.isBlank()) {
            NetworkInterface byName = NetworkInterface.getByName(pref);
            if (byName != null && byName.isUp() && byName.supportsMulticast()) {
                return byName;
            }
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || !nic.supportsMulticast()) {
                    continue;
                }
                for (InetAddress addr : Collections.list(nic.getInetAddresses())) {
                    if (addr.getHostAddress().equals(pref)) {
                        return nic;
                    }
                }
            }
        }

        // Auto-select first active non-loopback, non-APIPA IPv4 multicast interface
        Enumeration<NetworkInterface> nics = NetworkInterface.getNetworkInterfaces();
        if (nics != null) {
            for (NetworkInterface nic : Collections.list(nics)) {
                if (!nic.isUp() || nic.isLoopback() || !nic.supportsMulticast()) {
                    continue;
                }
                String display = nic.getDisplayName().toLowerCase();
                if (display.contains("virtual") || display.contains("wsl") || display.contains("hyper-v")) {
                    continue;
                }
                for (InetAddress addr : Collections.list(nic.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLinkLocalAddress()) {
                        return nic;
                    }
                }
            }
        }
        return NetworkInterface.getByInetAddress(InetAddress.getLoopbackAddress());
    }
}
