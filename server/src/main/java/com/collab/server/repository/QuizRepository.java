package com.collab.server.repository;

import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.server.model.QuizEntity;
import com.collab.server.model.QuizQuestionEntity;
import com.collab.server.model.QuizSubmissionEntity;

import java.util.List;
import java.util.Optional;

public interface QuizRepository {
    List<QuizEntity> listActiveQuizzes(Long roomId);

    int countQuestions(long quizId);

    Optional<QuizEntity> findQuizById(long quizId);

    List<QuizQuestionEntity> findQuestionsByQuizId(long quizId);

    QuizEntity createQuiz(CreateQuizRequest request, long createdBy);

    boolean hasUserSubmitted(long quizId, long userId);

    QuizSubmissionEntity saveSubmissionAtomic(
            long quizId,
            long userId,
            int score,
            int maxScore,
            long durationMs,
            List<GradedAnswer> answers
    );

    List<QuizSubmissionEntity> findLeaderboard(long quizId, int limit);

    record GradedAnswer(long questionId, int selectedIndex, boolean correct) {
    }
}
