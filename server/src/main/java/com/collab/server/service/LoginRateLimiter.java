package com.collab.server.service;

import com.collab.common.exception.AuthException;
import com.collab.common.exception.ErrorCode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe sliding-window login and registration rate limiter keyed by IP/username with bounded eviction.
 */
public final class LoginRateLimiter {

    private static final int MAX_TRACKED_KEYS = 2_048;

    private final int maxAttempts;
    private final Duration window;
    private final Clock clock;
    private final ConcurrentHashMap<String, AttemptWindow> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(int maxAttempts, Duration window) {
        this(maxAttempts, window, Clock.systemUTC());
    }

    public LoginRateLimiter(int maxAttempts, Duration window, Clock clock) {
        this.maxAttempts = maxAttempts;
        this.window = Objects.requireNonNull(window, "window");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public void checkAllowed(String key) {
        checkAllowed(key, maxAttempts);
    }

    public void checkAllowed(String key, int customLimit) {
        Instant now = clock.instant();
        AttemptWindow entry = attempts.get(key);
        if (entry != null) {
            if (now.isAfter(entry.windowStart().plus(window))) {
                attempts.remove(key, entry);
                return;
            }
            if (entry.failures() >= customLimit) {
                throw new AuthException(ErrorCode.RATE_LIMITED,
                        "Too many authentication attempts. Please retry later.");
            }
        }
    }

    public void recordFailure(String key) {
        Instant now = clock.instant();
        if (attempts.size() >= MAX_TRACKED_KEYS) {
            attempts.entrySet().removeIf(e -> now.isAfter(e.getValue().windowStart().plus(window)));
        }
        attempts.compute(key, (k, existing) -> {
            if (existing == null || now.isAfter(existing.windowStart().plus(window))) {
                return new AttemptWindow(now, 1);
            }
            return new AttemptWindow(existing.windowStart(), existing.failures() + 1);
        });
    }

    public void recordSuccess(String key) {
        attempts.remove(key);
    }

    private record AttemptWindow(Instant windowStart, int failures) {
    }
}
