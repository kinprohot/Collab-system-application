package com.collab.common.dto.auth;

public record UserSummaryDto(long userId, String username, String displayName, String role) {
}
