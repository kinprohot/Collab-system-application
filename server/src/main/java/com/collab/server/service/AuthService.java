package com.collab.server.service;

import com.collab.common.crypto.HmacTokenService;
import com.collab.common.dto.auth.AuthResponse;
import com.collab.common.dto.auth.UserSummaryDto;
import com.collab.common.exception.AuthException;
import com.collab.common.validation.InputValidator;
import com.collab.server.model.UserEntity;
import com.collab.server.repository.UserRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Handles user registration, BCrypt authentication, and HMAC session token issuance/validation.
 */
public final class AuthService {

    private static final Duration SESSION_TTL = Duration.ofHours(12);
    private static final int MAX_IP_FAILURES_PER_WINDOW = 20;
    private static final int MAX_REGISTRATIONS_PER_IP = 15;

    private final UserRepository userRepository;
    private final PasswordService passwordService;
    private final HmacTokenService tokenService;
    private final LoginRateLimiter rateLimiter;

    public AuthService(
            UserRepository userRepository,
            PasswordService passwordService,
            HmacTokenService tokenService,
            LoginRateLimiter rateLimiter
    ) {
        this.userRepository = Objects.requireNonNull(userRepository, "userRepository");
        this.passwordService = Objects.requireNonNull(passwordService, "passwordService");
        this.tokenService = Objects.requireNonNull(tokenService, "tokenService");
        this.rateLimiter = Objects.requireNonNull(rateLimiter, "rateLimiter");
    }

    public AuthResponse register(String rawUsername, String rawDisplayName, String rawPassword) {
        return register(rawUsername, rawDisplayName, rawPassword, "local");
    }

    public AuthResponse register(String rawUsername, String rawDisplayName, String rawPassword, String clientIp) {
        String ip = clientIp == null || clientIp.isBlank() ? "unknown" : clientIp;
        String regKey = "reg-ip:" + ip;
        rateLimiter.checkAllowed(regKey, MAX_REGISTRATIONS_PER_IP);

        String username = InputValidator.validateUsername(rawUsername);
        String displayName = InputValidator.validateDisplayName(rawDisplayName);
        String passwordHash = passwordService.hash(rawPassword);

        if (userRepository.findByUsername(username).isPresent()) {
            rateLimiter.recordFailure(regKey);
            throw new com.collab.common.exception.CollabException(
                    com.collab.common.exception.ErrorCode.CONFLICT, "Username already taken");
        }
        rateLimiter.recordFailure(regKey);
        UserEntity created = userRepository.create(username, passwordHash, displayName, "MEMBER");
        return buildAuthResponse(created);
    }

    public AuthResponse login(String rawUsername, String rawPassword, String clientIp) {
        String ip = clientIp == null || clientIp.isBlank() ? "unknown" : clientIp;
        String username = InputValidator.validateUsername(rawUsername);
        String rateKey = ip + ":" + username;
        String ipKey = "ip:" + ip;
        rateLimiter.checkAllowed(ipKey, MAX_IP_FAILURES_PER_WINDOW);
        rateLimiter.checkAllowed(rateKey);

        UserEntity user = userRepository.findByUsername(username).orElse(null);
        if (user == null || !passwordService.matches(rawPassword, user.passwordHash())) {
            rateLimiter.recordFailure(rateKey);
            rateLimiter.recordFailure(ipKey);
            throw new AuthException("Invalid username or password");
        }
        rateLimiter.recordSuccess(rateKey);
        return buildAuthResponse(user);
    }

    public HmacTokenService.TokenClaims verifyToken(String token) {
        return tokenService.verifyToken(token);
    }

    private AuthResponse buildAuthResponse(UserEntity user) {
        String token = tokenService.issueToken(user.id(), user.username(), user.role(), SESSION_TTL);
        long expMs = Instant.now().plus(SESSION_TTL).toEpochMilli();
        UserSummaryDto summary = new UserSummaryDto(user.id(), user.username(), user.displayName(), user.role());
        return new AuthResponse(summary, token, expMs);
    }
}
