package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;

public record QuizSummaryDto(
        long id,
        Long roomId,
        String title,
        String description,
        int durationSec,
        int questionCount
) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
}
