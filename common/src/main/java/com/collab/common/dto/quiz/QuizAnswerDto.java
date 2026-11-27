package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;

public record QuizAnswerDto(long questionId, int selectedIndex) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;
}
