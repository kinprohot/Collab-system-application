package com.collab.common.exception;

import java.io.Serial;

/**
 * Raised when an outbound HTTP target violates SSRF network/protocol safety rules.
 */
public class SsrfBlockedException extends CollabException {
    @Serial
    private static final long serialVersionUID = 1L;

    public SsrfBlockedException(String message) {
        super(ErrorCode.SSRF_BLOCKED, message);
    }

    public SsrfBlockedException(String message, Throwable cause) {
        super(ErrorCode.SSRF_BLOCKED, message, cause);
    }
}
