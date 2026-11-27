package com.collab.common.exception;

import java.io.Serial;

/**
 * Raised when wire framing, magic bytes, packet sizes, or checksums violate protocol rules.
 */
public class ProtocolException extends CollabException {
    @Serial
    private static final long serialVersionUID = 1L;

    public ProtocolException(String message) {
        super(ErrorCode.PROTOCOL_ERROR, message);
    }

    public ProtocolException(String message, Throwable cause) {
        super(ErrorCode.PROTOCOL_ERROR, message, cause);
    }
}
