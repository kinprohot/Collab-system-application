package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record CreateQuestionRequest(
        String prompt,
        List<String> options,
        int correctIndex,
        int points
) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    public CreateQuestionRequest {
        options = options == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(options));
    }
}
