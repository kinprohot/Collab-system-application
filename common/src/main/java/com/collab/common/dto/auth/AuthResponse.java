package com.collab.common.dto.auth;

public record AuthResponse(UserSummaryDto user, String sessionToken, long expiresAtEpochMs) {
}
