package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record QuizSubmissionDto(
        long quizId,
        long durationMs,
        List<QuizAnswerDto> answers
) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    public QuizSubmissionDto {
        answers = answers == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(answers));
    }
}
