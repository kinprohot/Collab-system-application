package com.collab.common.http;

import com.collab.common.exception.SsrfBlockedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SsrfGuardTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "file:///etc/passwd",
            "ftp://example.com/a",
            "http://user:pass@example.com/",
            "https://example.com:8443/secret",
            "http://127.0.0.1/admin",
            "http://[::1]/",
            "http://169.254.169.254/latest/meta-data/",
            "http://10.0.0.5/",
            "http://172.16.0.1/",
            "http://192.168.1.1/",
            "http://100.64.0.1/",
            "http://0.0.0.0/"
    })
    void validateAndResolve_blocksDangerousUrlsAndPrivateIps(String rawUrl) {
        DnsResolver literalResolver = host -> new InetAddress[]{InetAddress.getByName(host)};
        SsrfGuard guard = new SsrfGuard(literalResolver);

        assertThatThrownBy(() -> guard.validateAndResolve(URI.create(rawUrl)))
                .isInstanceOf(SsrfBlockedException.class);
    }

    @Test
    void validateAndResolve_rejectsMixedPublicAndPrivateDnsRecords() {
        DnsResolver mixedDns = host -> new InetAddress[]{
                InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34}),
                InetAddress.getByAddress(host, new byte[]{10, 0, 0, 1})
        };
        SsrfGuard guard = new SsrfGuard(mixedDns);

        assertThatThrownBy(() -> guard.validateAndResolve(URI.create("https://dual.example.org/")))
                .isInstanceOf(SsrfBlockedException.class);
    }

    @Test
    void validateAndResolve_rejectsIpv4MappedIpv6Loopback() {
        // ::ffff:127.0.0.1 encoded as 16 bytes
        DnsResolver mappedResolver = host -> new InetAddress[]{
                InetAddress.getByAddress(host, new byte[]{
                        0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff, (byte) 0xff, 127, 0, 0, 1
                })
        };
        SsrfGuard guard = new SsrfGuard(mappedResolver);

        assertThatThrownBy(() -> guard.validateAndResolve(URI.create("http://mapped.example.org/")))
                .isInstanceOf(SsrfBlockedException.class);
    }

    @Test
    void validateAndResolve_allowsVerifiedPublicIpAndPinsAddress() {
        DnsResolver publicDns = host -> new InetAddress[]{
                InetAddress.getByAddress(host, new byte[]{93, (byte) 184, (byte) 216, 34})
        };
        SsrfGuard guard = new SsrfGuard(publicDns);

        SsrfGuard.ValidatedTarget target = guard.validateAndResolve(URI.create("https://example.com/article"));
        assertThat(target.port()).isEqualTo(443);
        assertThat(target.pinnedAddress().getHostAddress()).isEqualTo("93.184.216.34");
    }
}
