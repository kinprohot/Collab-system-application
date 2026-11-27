package com.collab.server.model;

import java.util.List;

/**
 * Server-internal quiz question holding {@code correctIndex}; never serialized to clients.
 */
public record QuizQuestionEntity(
        long id,
        long quizId,
        int questionOrder,
        String prompt,
        List<String> options,
        int correctIndex,
        int points
) {
    public QuizQuestionEntity {
        options = options == null ? List.of() : List.copyOf(options);
    }
}
