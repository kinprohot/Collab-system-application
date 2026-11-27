package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;

public record LeaderboardEntryDto(
        int rank,
        long userId,
        String username,
        String displayName,
        int score,
        int maxScore,
        long durationMs,
        long submittedAtEpochMs
) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
}
