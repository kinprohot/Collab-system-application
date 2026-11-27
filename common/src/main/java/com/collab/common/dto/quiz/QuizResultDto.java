package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;

public record QuizResultDto(
        long quizId,
        long submissionId,
        int score,
        int maxScore,
        int correctCount,
        int totalQuestions,
        long durationMs
) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
}
