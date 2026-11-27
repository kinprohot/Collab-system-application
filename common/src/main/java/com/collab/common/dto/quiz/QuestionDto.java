package com.collab.common.dto.quiz;

import java.io.Serial;
import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Question sent to quiz takers — intentionally excludes the correct answer index.
 */
public record QuestionDto(
        long id,
        int questionOrder,
        String prompt,
        List<String> options,
        int points
) implements Serializable {
    @Serial
    private static final long serialVersionUID = 1L;

    public QuestionDto {
        options = options == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(options));
    }
}
