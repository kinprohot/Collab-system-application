package com.collab.common.exception;

/**
 * Canonical error codes returned across TCP control responses and service boundaries.
 */
public enum ErrorCode {
    VALIDATION_ERROR,
    AUTH_FAILED,
    UNAUTHORIZED,
    FORBIDDEN,
    RATE_LIMITED,
    NOT_FOUND,
    CONFLICT,
    PROTOCOL_ERROR,
    SSRF_BLOCKED,
    TRANSFER_ERROR,
    INTERNAL_ERROR
}
