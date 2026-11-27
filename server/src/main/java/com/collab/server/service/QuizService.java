package com.collab.server.service;

import com.collab.common.crypto.HmacTokenService;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuestionDto;
import com.collab.common.dto.quiz.QuizAnswerDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import com.collab.common.exception.AuthException;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.exception.ValidationException;
import com.collab.server.model.QuizEntity;
import com.collab.server.model.QuizQuestionEntity;
import com.collab.server.model.QuizSubmissionEntity;
import com.collab.server.repository.QuizRepository;
import com.collab.server.repository.RoomRepository;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pure business logic for quiz management, RBAC &amp; room checks, server-side auto-grading,
 * and leaderboard calculation.
 */
public final class QuizService {

    private static final int MAX_TITLE_LEN = 160;
    private static final int MAX_DESC_LEN = 500;
    private static final int MAX_PROMPT_LEN = 1000;
    private static final int MAX_OPTION_LEN = 255;
    private static final long TIMING_GRACE_MS = 30_000L;

    private final QuizRepository quizRepository;
    private final RoomRepository roomRepository;
    private final HmacTokenService tokenService;
    private final ConcurrentHashMap<String, Instant> activeAttemptStarts = new ConcurrentHashMap<>();

    public QuizService(QuizRepository quizRepository, HmacTokenService tokenService) {
        this(quizRepository, null, tokenService);
    }

    public QuizService(QuizRepository quizRepository, RoomRepository roomRepository, HmacTokenService tokenService) {
        this.quizRepository = Objects.requireNonNull(quizRepository, "quizRepository");
        this.roomRepository = roomRepository;
        this.tokenService = Objects.requireNonNull(tokenService, "tokenService");
    }

    public List<QuizSummaryDto> listActiveQuizzes(String sessionToken, Long roomId) {
        HmacTokenService.TokenClaims claims = tokenService.verifyToken(sessionToken);
        if (roomId != null) {
            ensureRoomAccess(roomId, claims.userId());
        }
        return quizRepository.listActiveQuizzes(roomId).stream()
                .map(q -> new QuizSummaryDto(
                        q.id(), q.roomId(), q.title(), q.description(),
                        q.durationSec(), quizRepository.countQuestions(q.id())))
                .toList();
    }

    public QuizSummaryDto createQuiz(String sessionToken, CreateQuizRequest request) {
        HmacTokenService.TokenClaims claims = tokenService.verifyToken(sessionToken);
        if (!"TEACHER".equalsIgnoreCase(claims.role()) && !"ADMIN".equalsIgnoreCase(claims.role())) {
            throw new AuthException(ErrorCode.FORBIDDEN, "Only teachers can create quizzes");
        }
        if (request == null || request.title() == null || request.title().isBlank()
                || request.title().trim().length() > MAX_TITLE_LEN) {
            throw new ValidationException("Quiz title must be 1-" + MAX_TITLE_LEN + " characters");
        }
        if (request.description() != null && request.description().trim().length() > MAX_DESC_LEN) {
            throw new ValidationException("Quiz description must be at most " + MAX_DESC_LEN + " characters");
        }
        if (request.durationSec() < 10 || request.durationSec() > 7200) {
            throw new ValidationException("Quiz duration must be between 10 and 7200 seconds");
        }
        if (request.questions().isEmpty() || request.questions().size() > 50) {
            throw new ValidationException("Quiz must contain between 1 and 50 questions");
        }
        if (request.roomId() != null) {
            ensureRoomAccess(request.roomId(), claims.userId());
        }
        for (CreateQuestionRequest q : request.questions()) {
            if (q.prompt() == null || q.prompt().isBlank() || q.prompt().length() > MAX_PROMPT_LEN
                    || q.options().size() < 2 || q.options().size() > 6) {
                throw new ValidationException("Each question needs a prompt (<=1000 chars) and 2-6 options");
            }
            for (String opt : q.options()) {
                if (opt == null || opt.isBlank() || opt.length() > MAX_OPTION_LEN) {
                    throw new ValidationException("Each quiz option must be 1-" + MAX_OPTION_LEN + " characters");
                }
            }
            if (q.correctIndex() < 0 || q.correctIndex() >= q.options().size()) {
                throw new ValidationException("correctIndex out of bounds");
            }
            if (q.points() <= 0 || q.points() > 100) {
                throw new ValidationException("Question points must be 1..100");
            }
        }

        QuizEntity created = quizRepository.createQuiz(request, claims.userId());
        return new QuizSummaryDto(created.id(), created.roomId(), created.title(),
                created.description(), created.durationSec(), request.questions().size());
    }

    public QuizDetailDto startQuizAttempt(String sessionToken, long quizId) {
        HmacTokenService.TokenClaims claims = tokenService.verifyToken(sessionToken);
        QuizEntity quiz = quizRepository.findQuizById(quizId)
                .orElseThrow(() -> new CollabException(ErrorCode.NOT_FOUND, "Quiz not found: " + quizId));
        if (!quiz.active()) {
            throw new CollabException(ErrorCode.CONFLICT, "Quiz is inactive");
        }
        ensureRoomAccess(quiz.roomId(), claims.userId());

        activeAttemptStarts.putIfAbsent(attemptKey(quiz.id(), claims.userId()), Instant.now());
        List<QuizQuestionEntity> questions = quizRepository.findQuestionsByQuizId(quizId);
        List<QuestionDto> sanitized = questions.stream()
                .map(q -> new QuestionDto(q.id(), q.questionOrder(), q.prompt(), q.options(), q.points()))
                .toList();
        QuizSummaryDto summary = new QuizSummaryDto(
                quiz.id(), quiz.roomId(), quiz.title(), quiz.description(), quiz.durationSec(), sanitized.size());
        return new QuizDetailDto(summary, sanitized);
    }

    public QuizResultDto submitAnswers(String sessionToken, QuizSubmissionDto submission) {
        HmacTokenService.TokenClaims claims = tokenService.verifyToken(sessionToken);
        if (submission == null || submission.durationMs() < 0) {
            throw new ValidationException("Invalid quiz submission");
        }
        QuizEntity quiz = quizRepository.findQuizById(submission.quizId())
                .orElseThrow(() -> new CollabException(ErrorCode.NOT_FOUND, "Quiz not found"));
        if (!quiz.active()) {
            throw new CollabException(ErrorCode.CONFLICT, "Quiz is inactive");
        }
        ensureRoomAccess(quiz.roomId(), claims.userId());
        if (quizRepository.hasUserSubmitted(quiz.id(), claims.userId())) {
            throw new CollabException(ErrorCode.CONFLICT, "You have already submitted this quiz");
        }

        Instant startedAt = activeAttemptStarts.remove(attemptKey(quiz.id(), claims.userId()));
        long serverElapsedMs = startedAt == null ? 0L : Math.max(0L, Duration.between(startedAt, Instant.now()).toMillis());
        long effectiveDurationMs = Math.max(serverElapsedMs, submission.durationMs());
        long maxAllowedMs = (long) quiz.durationSec() * 1000L + TIMING_GRACE_MS;
        if (effectiveDurationMs > maxAllowedMs) {
            throw new ValidationException("Submission exceeded quiz duration window");
        }

        List<QuizQuestionEntity> questions = quizRepository.findQuestionsByQuizId(quiz.id());
        Map<Long, Integer> selectedByQuestionId = new HashMap<>();
        for (QuizAnswerDto ans : submission.answers()) {
            selectedByQuestionId.put(ans.questionId(), ans.selectedIndex());
        }

        int totalScore = 0;
        int maxScore = 0;
        int correctCount = 0;
        List<QuizRepository.GradedAnswer> graded = new ArrayList<>();

        for (QuizQuestionEntity q : questions) {
            maxScore += q.points();
            int selected = selectedByQuestionId.getOrDefault(q.id(), -1);
            boolean correct = selected == q.correctIndex();
            if (correct) {
                totalScore += q.points();
                correctCount++;
            }
            graded.add(new QuizRepository.GradedAnswer(q.id(), selected, correct));
        }

        QuizSubmissionEntity saved = quizRepository.saveSubmissionAtomic(
                quiz.id(), claims.userId(), totalScore, maxScore, effectiveDurationMs, graded);
        return new QuizResultDto(quiz.id(), saved.id(), totalScore, maxScore,
                correctCount, questions.size(), effectiveDurationMs);
    }

    public List<LeaderboardEntryDto> getLeaderboard(String sessionToken, long quizId, int limit) {
        HmacTokenService.TokenClaims claims = tokenService.verifyToken(sessionToken);
        quizRepository.findQuizById(quizId).ifPresent(quiz -> ensureRoomAccess(quiz.roomId(), claims.userId()));
        List<QuizSubmissionEntity> rows = quizRepository.findLeaderboard(quizId, limit <= 0 ? 20 : limit);
        List<LeaderboardEntryDto> entries = new ArrayList<>(rows.size());
        int rank = 1;
        for (QuizSubmissionEntity row : rows) {
            entries.add(new LeaderboardEntryDto(
                    rank++,
                    row.userId(),
                    row.username(),
                    row.displayName(),
                    row.score(),
                    row.maxScore(),
                    row.durationMs(),
                    row.submittedAt().toEpochMilli()
            ));
        }
        return entries;
    }

    private void ensureRoomAccess(Long roomId, long userId) {
        if (roomRepository != null && roomId != null && !roomRepository.isMember(roomId, userId)) {
            throw new AuthException(ErrorCode.FORBIDDEN, "User is not a member of quiz room " + roomId);
        }
    }

    private static String attemptKey(long quizId, long userId) {
        return quizId + ":" + userId;
    }
}
