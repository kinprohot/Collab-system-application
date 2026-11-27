package com.collab.server.service;

import com.collab.common.exception.AuthException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginRateLimiterTest {

    @Test
    void recordFailure_blocksAfterFiveAttemptsAndRecoversAfterWindow() {
        AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2026-11-27T00:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public ZoneOffset getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return now.get();
            }
        };

        LoginRateLimiter limiter = new LoginRateLimiter(5, Duration.ofSeconds(60), mutableClock);
        String key = "127.0.0.1:alice";

        for (int i = 0; i < 5; i++) {
            limiter.checkAllowed(key);
            limiter.recordFailure(key);
        }

        assertThatThrownBy(() -> limiter.checkAllowed(key))
                .isInstanceOf(AuthException.class);

        now.set(now.get().plusSeconds(61));
        assertThatCode(() -> limiter.checkAllowed(key)).doesNotThrowAnyException();

        limiter.recordSuccess(key);
        assertThatCode(() -> limiter.checkAllowed(key)).doesNotThrowAnyException();
    }
}
