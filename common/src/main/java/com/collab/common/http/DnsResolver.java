package com.collab.common.http;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * Abstracts DNS resolution for SSRF validation and deterministic testing.
 */
@FunctionalInterface
public interface DnsResolver {
    InetAddress[] resolveAll(String host) throws UnknownHostException;

    static DnsResolver system() {
        return InetAddress::getAllByName;
    }
}
