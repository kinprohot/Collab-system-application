package com.collab.common.exception;

import java.io.Serial;

/**
 * Raised when authentication, session token verification, or login throttling fails.
 */
public class AuthException extends CollabException {
    @Serial
    private static final long serialVersionUID = 1L;

    public AuthException(String message) {
        super(ErrorCode.AUTH_FAILED, message);
    }

    public AuthException(ErrorCode errorCode, String message) {
        super(errorCode, message);
    }

    public AuthException(String message, Throwable cause) {
        super(ErrorCode.AUTH_FAILED, message, cause);
    }
}
