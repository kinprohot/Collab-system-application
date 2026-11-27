package com.collab.server.service;

import com.collab.common.exception.AuthException;
import com.collab.common.validation.InputValidator;
import org.mindrot.jbcrypt.BCrypt;

/**
 * BCrypt password hashing and verification enforcing the 72-byte input ceiling.
 */
public final class PasswordService {

    private final int workFactor;

    public PasswordService() {
        this(12);
    }

    public PasswordService(int workFactor) {
        if (workFactor < 4 || workFactor > 15) {
            throw new IllegalArgumentException("BCrypt work factor must be between 4 and 15");
        }
        this.workFactor = workFactor;
    }

    public String hash(String rawPassword) {
        String valid = InputValidator.validatePassword(rawPassword);
        return BCrypt.hashpw(valid, BCrypt.gensalt(workFactor));
    }

    public boolean matches(String rawPassword, String bcryptHash) {
        if (rawPassword == null || bcryptHash == null || bcryptHash.isBlank()) {
            return false;
        }
        try {
            return BCrypt.checkpw(rawPassword, bcryptHash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public void verifyOrThrow(String rawPassword, String bcryptHash) {
        if (!matches(rawPassword, bcryptHash)) {
            throw new AuthException("Invalid username or password");
        }
    }
}
