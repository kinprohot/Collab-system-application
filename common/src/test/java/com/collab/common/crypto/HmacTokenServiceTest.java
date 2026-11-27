package com.collab.common.crypto;

import com.collab.common.exception.AuthException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HmacTokenServiceTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef";

    @Test
    void issueAndVerify_roundTripValidToken() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-27T00:00:00Z"), ZoneOffset.UTC);
        HmacTokenService service = new HmacTokenService(SECRET, clock);

        String token = service.issueToken(7L, "alice", "MEMBER", Duration.ofHours(1));
        HmacTokenService.TokenClaims claims = service.verifyToken(token);

        assertThat(claims.userId()).isEqualTo(7L);
        assertThat(claims.username()).isEqualTo("alice");
        assertThat(claims.role()).isEqualTo("MEMBER");
    }

    @Test
    void verify_rejectsTamperedOrExpiredToken() {
        Instant t0 = Instant.parse("2026-11-27T00:00:00Z");
        HmacTokenService issuer = new HmacTokenService(SECRET, Clock.fixed(t0, ZoneOffset.UTC));
        String token = issuer.issueToken(7L, "alice", "MEMBER", Duration.ofSeconds(60));

        String tampered = token.substring(0, token.length() - 2) + "XX";
        assertThatThrownBy(() -> issuer.verifyToken(tampered))
                .isInstanceOf(AuthException.class);

        HmacTokenService expiredChecker = new HmacTokenService(
                SECRET, Clock.fixed(t0.plusSeconds(61), ZoneOffset.UTC));
        assertThatThrownBy(() -> expiredChecker.verifyToken(token))
                .isInstanceOf(AuthException.class);
    }
}
