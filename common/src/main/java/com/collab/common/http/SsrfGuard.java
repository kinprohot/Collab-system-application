package com.collab.common.http;

import com.collab.common.exception.SsrfBlockedException;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Objects;

/**
 * Enforces strict SSRF validation: restricts scheme/port/userinfo and blocks private, loopback,
 * link-local (cloud metadata 169.254.169.254), CGNAT, ULA, and IPv4-mapped IPv6 targets across all DNS records.
 */
public final class SsrfGuard {

    private final DnsResolver dnsResolver;

    public SsrfGuard() {
        this(DnsResolver.system());
    }

    public SsrfGuard(DnsResolver dnsResolver) {
        this.dnsResolver = Objects.requireNonNull(dnsResolver, "dnsResolver");
    }

    public ValidatedTarget validateAndResolve(URI uri) {
        if (uri == null || !uri.isAbsolute()) {
            throw new SsrfBlockedException("URL must be absolute");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new SsrfBlockedException("Blocked URL scheme: " + scheme);
        }
        if (uri.getRawUserInfo() != null && !uri.getRawUserInfo().isEmpty()) {
            throw new SsrfBlockedException("URL userinfo is forbidden");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new SsrfBlockedException("URL host is missing");
        }
        String normalizedHost = stripIpv6Brackets(host);
        int port = uri.getPort();
        int effectivePort = port == -1 ? ("https".equals(scheme) ? 443 : 80) : port;
        if (effectivePort != 80 && effectivePort != 443) {
            throw new SsrfBlockedException("Blocked non-standard HTTP port: " + effectivePort);
        }

        InetAddress[] addresses;
        try {
            addresses = dnsResolver.resolveAll(normalizedHost);
        } catch (UnknownHostException ex) {
            throw new SsrfBlockedException("DNS resolution failed for host", ex);
        }
        if (addresses == null || addresses.length == 0) {
            throw new SsrfBlockedException("No DNS addresses returned for host");
        }
        for (InetAddress addr : addresses) {
            if (isBlockedAddress(addr)) {
                throw new SsrfBlockedException("Blocked non-public IP address");
            }
        }
        return new ValidatedTarget(uri, scheme, normalizedHost, effectivePort, addresses[0]);
    }

    public static boolean isBlockedAddress(InetAddress address) {
        if (address == null
                || address.isAnyLocalAddress()
                || address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address && bytes.length == 4) {
            return isBlockedIpv4Bytes(bytes);
        }
        if (address instanceof Inet6Address && bytes.length == 16) {
            if (isIpv4MappedIpv6(bytes)) {
                byte[] v4 = new byte[4];
                System.arraycopy(bytes, 12, v4, 0, 4);
                return isBlockedIpv4Bytes(v4);
            }
            int firstByte = bytes[0] & 0xFF;
            // fc00::/7 Unique Local Address (ULA) and fe80::/10 link-local
            if ((firstByte & 0xFE) == 0xFC) {
                return true;
            }
            if (firstByte == 0xFE && ((bytes[1] & 0xC0) == 0x80)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isBlockedIpv4Bytes(byte[] b) {
        int b0 = b[0] & 0xFF;
        int b1 = b[1] & 0xFF;
        int b2 = b[2] & 0xFF;
        if (b0 == 0 || b0 == 10 || b0 == 127) {
            return true;
        }
        if (b0 == 100 && b1 >= 64 && b1 <= 127) { // CGNAT 100.64.0.0/10
            return true;
        }
        if (b0 == 169 && b1 == 254) { // Link-local / Cloud metadata
            return true;
        }
        if (b0 == 172 && b1 >= 16 && b1 <= 31) {
            return true;
        }
        if (b0 == 192 && b1 == 168) {
            return true;
        }
        if (b0 == 192 && b1 == 0 && (b2 == 0 || b2 == 2)) {
            return true;
        }
        if (b0 == 198 && (b1 == 18 || b1 == 19 || (b1 == 51 && b2 == 100))) {
            return true;
        }
        if (b0 == 203 && b1 == 0 && b2 == 113) {
            return true;
        }
        return b0 >= 224; // Multicast + reserved 240.0.0.0/4
    }

    private static boolean isIpv4MappedIpv6(byte[] b) {
        for (int i = 0; i < 10; i++) {
            if (b[i] != 0) {
                return false;
            }
        }
        return (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF;
    }

    private static String stripIpv6Brackets(String host) {
        if (host.startsWith("[") && host.endsWith("]") && host.length() > 2) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    public record ValidatedTarget(
            URI originalUri,
            String scheme,
            String host,
            int port,
            InetAddress pinnedAddress
    ) {
    }
}
