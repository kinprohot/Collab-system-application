package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record CreateQuizRequest(
        Long roomId,
        String title,
        String description,
        int durationSec,
        List<CreateQuestionRequest> questions
) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    public CreateQuizRequest {
        questions = questions == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(questions));
    }
}
