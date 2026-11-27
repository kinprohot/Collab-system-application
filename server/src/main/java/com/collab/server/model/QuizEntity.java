package com.collab.server.model;

import java.time.Instant;

public record QuizEntity(
        long id,
        Long roomId,
        String title,
        String description,
        int durationSec,
        long createdBy,
        boolean active,
        Instant createdAt
) {
}
