package com.collab.common.exception;

import java.io.Serial;

/**
 * Raised when user input, filenames, or DTO invariants fail validation.
 */
public class ValidationException extends CollabException {
    @Serial
    private static final long serialVersionUID = 1L;

    public ValidationException(String message) {
        super(ErrorCode.VALIDATION_ERROR, message);
    }
}
