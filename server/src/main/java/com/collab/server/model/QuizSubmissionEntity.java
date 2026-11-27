package com.collab.server.model;

import java.time.Instant;

public record QuizSubmissionEntity(
        long id,
        long quizId,
        long userId,
        String username,
        String displayName,
        int score,
        int maxScore,
        long durationMs,
        Instant submittedAt
) {
}
