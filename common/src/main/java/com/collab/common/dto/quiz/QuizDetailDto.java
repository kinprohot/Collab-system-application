package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record QuizDetailDto(
        QuizSummaryDto summary,
        List<QuestionDto> questions
) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    public QuizDetailDto {
        questions = questions == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(questions));
    }
}
