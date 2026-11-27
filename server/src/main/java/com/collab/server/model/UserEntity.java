package com.collab.server.model;

import java.time.Instant;

public record UserEntity(
        long id,
        String username,
        String passwordHash,
        String displayName,
        String role,
        Instant createdAt
) {
}
