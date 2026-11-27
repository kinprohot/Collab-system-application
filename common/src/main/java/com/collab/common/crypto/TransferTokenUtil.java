package com.collab.common.crypto;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * Generates cryptographically strong single-use tokens for P2P handshakes.
 */
public final class TransferTokenUtil {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int TOKEN_BYTES = 32;

    private TransferTokenUtil() {
    }

    public static String generateToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
