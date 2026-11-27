package com.collab.common.crypto;

import com.collab.common.exception.AuthException;
import com.collab.common.exception.ErrorCode;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;

/**
 * Issues and verifies HMAC-SHA256 signed session tokens shared between the TCP server and RMI Quiz server.
 */
public final class HmacTokenService {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final int MIN_SECRET_BYTES = 32;

    private final byte[] secretBytes;
    private final Clock clock;

    public HmacTokenService(String secret) {
        this(secret, Clock.systemUTC());
    }

    public HmacTokenService(String secret, Clock clock) {
        Objects.requireNonNull(secret, "secret");
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("TOKEN_HMAC_SECRET must be at least 32 UTF-8 bytes");
        }
        this.secretBytes = bytes;
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public String issueToken(long userId, String username, String role, Duration ttl) {
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(role, "role");
        Objects.requireNonNull(ttl, "ttl");
        long expEpochSec = clock.instant().plus(ttl).getEpochSecond();
        String payload = userId + ":" + username + ":" + role + ":" + expEpochSec;
        String encodedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        String signature = sign(encodedPayload);
        return encodedPayload + "." + signature;
    }

    public TokenClaims verifyToken(String token) {
        if (token == null || token.isBlank()) {
            throw new AuthException(ErrorCode.UNAUTHORIZED, "Missing session token");
        }
        int dotIdx = token.indexOf('.');
        if (dotIdx <= 0 || dotIdx == token.length() - 1) {
            throw new AuthException(ErrorCode.UNAUTHORIZED, "Malformed session token");
        }
        String encodedPayload = token.substring(0, dotIdx);
        String providedSig = token.substring(dotIdx + 1);
        String expectedSig = sign(encodedPayload);
        if (!MessageDigest.isEqual(
                expectedSig.getBytes(StandardCharsets.UTF_8),
                providedSig.getBytes(StandardCharsets.UTF_8))) {
            throw new AuthException(ErrorCode.UNAUTHORIZED, "Invalid session token signature");
        }

        String decoded;
        try {
            decoded = new String(Base64.getUrlDecoder().decode(encodedPayload), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            throw new AuthException(ErrorCode.UNAUTHORIZED, "Corrupt session token encoding");
        }

        String[] parts = decoded.split(":", -1);
        if (parts.length != 4) {
            throw new AuthException(ErrorCode.UNAUTHORIZED, "Invalid session token payload");
        }
        try {
            long userId = Long.parseLong(parts[0]);
            String username = parts[1];
            String role = parts[2];
            Instant expiresAt = Instant.ofEpochSecond(Long.parseLong(parts[3]));
            if (clock.instant().isAfter(expiresAt)) {
                throw new AuthException(ErrorCode.UNAUTHORIZED, "Session token expired");
            }
            return new TokenClaims(userId, username, role, expiresAt);
        } catch (NumberFormatException ex) {
            throw new AuthException(ErrorCode.UNAUTHORIZED, "Malformed token claims");
        }
    }

    private String sign(String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secretBytes, HMAC_ALG));
            byte[] rawSig = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(rawSig);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 failure", ex);
        }
    }

    public record TokenClaims(long userId, String username, String role, Instant expiresAt) {
    }
}
