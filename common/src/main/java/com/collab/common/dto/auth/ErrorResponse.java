package com.collab.common.dto.auth;

import com.collab.common.exception.ErrorCode;

public record ErrorResponse(ErrorCode code, String message) {
}
