package com.collab.server.service;

import com.collab.common.crypto.HmacTokenService;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class QuizServiceTest {

    @Mock
    private QuizRepository quizRepository;

    private HmacTokenService tokenService;
    private QuizService quizService;
    private String token;

    @BeforeEach
    void setUp() {
        tokenService = new HmacTokenService("0123456789abcdef0123456789abcdef");
        quizService = new QuizService(quizRepository, tokenService);
        token = tokenService.issueToken(5L, "alice", "MEMBER", Duration.ofHours(1));
    }

    @Test
    void startAttempt_stripsCorrectAnswerAndSubmit_gradesServerSide() {
        QuizEntity quiz = new QuizEntity(1L, 10L, "Sockets Quiz", "TCP vs UDP", 180, 2L, true, Instant.now());
        List<QuizQuestionEntity> questions = List.of(
                new QuizQuestionEntity(101L, 1L, 1, "Which is connection-oriented?", List.of("UDP", "TCP"), 1, 10),
                new QuizQuestionEntity(102L, 1L, 2, "Default RMI port?", List.of("1099", "8080"), 0, 15)
        );
        when(quizRepository.findQuizById(1L)).thenReturn(Optional.of(quiz));
        when(quizRepository.findQuestionsByQuizId(1L)).thenReturn(questions);

        QuizDetailDto detail = quizService.startQuizAttempt(token, 1L);
        assertThat(detail.questions()).hasSize(2);
        assertThat(detail.questions().get(0).prompt()).isEqualTo("Which is connection-oriented?");

        when(quizRepository.hasUserSubmitted(1L, 5L)).thenReturn(false);
        when(quizRepository.saveSubmissionAtomic(eq(1L), eq(5L), eq(10), eq(25), eq(14500L), anyList()))
                .thenReturn(new QuizSubmissionEntity(77L, 1L, 5L, "alice", "Alice", 10, 25, 14500L, Instant.now()));

        QuizResultDto result = quizService.submitAnswers(token, new QuizSubmissionDto(
                1L, 14500L, List.of(new QuizAnswerDto(101L, 1), new QuizAnswerDto(102L, 1))));
        assertThat(result.score()).isEqualTo(10);
        assertThat(result.maxScore()).isEqualTo(25);
        assertThat(result.correctCount()).isEqualTo(1);
    }

    @Test
    void submitAnswers_rejectsDuplicateSubmission() {
        when(quizRepository.findQuizById(1L)).thenReturn(
                Optional.of(new QuizEntity(1L, 10L, "Quiz", "", 60, 2L, true, Instant.now())));
        when(quizRepository.hasUserSubmitted(1L, 5L)).thenReturn(true);

        assertThatThrownBy(() -> quizService.submitAnswers(token, new QuizSubmissionDto(1L, 1000L, List.of())))
                .isInstanceOf(CollabException.class);
    }

    @Test
    void createQuiz_enforcesTeacherRoleAndRoomMembershipAndDurationWindow() {
        CreateQuizRequest req = new CreateQuizRequest(
                10L,
                "Midterm",
                "Network layers",
                60,
                List.of(new CreateQuestionRequest("OSI transport?", List.of("TCP", "IP"), 0, 10))
        );
        assertThatThrownBy(() -> quizService.createQuiz(token, req))
                .isInstanceOf(AuthException.class)
                .extracting(ex -> ((AuthException) ex).getErrorCode())
                .isEqualTo(ErrorCode.FORBIDDEN);

        RoomRepository roomRepo = mock(RoomRepository.class);
        QuizService guarded = new QuizService(quizRepository, roomRepo, tokenService);
        String teacherToken = tokenService.issueToken(2L, "prof", "TEACHER", Duration.ofHours(1));

        when(roomRepo.isMember(10L, 2L)).thenReturn(false);
        assertThatThrownBy(() -> guarded.createQuiz(teacherToken, req))
                .isInstanceOf(AuthException.class)
                .hasMessageContaining("member");

        when(roomRepo.isMember(10L, 2L)).thenReturn(true);
        when(quizRepository.createQuiz(any(), eq(2L)))
                .thenReturn(new QuizEntity(9L, 10L, "Midterm", "Network layers", 60, 2L, true, Instant.now()));
        QuizSummaryDto summary = guarded.createQuiz(teacherToken, req);
        assertThat(summary.id()).isEqualTo(9L);

        when(quizRepository.findQuizById(9L)).thenReturn(
                Optional.of(new QuizEntity(9L, 10L, "Midterm", "Network layers", 60, 2L, true, Instant.now())));
        when(roomRepo.isMember(10L, 5L)).thenReturn(false);
        assertThatThrownBy(() -> guarded.startQuizAttempt(token, 9L))
                .isInstanceOf(AuthException.class);

        when(roomRepo.isMember(10L, 5L)).thenReturn(true);
        when(quizRepository.hasUserSubmitted(9L, 5L)).thenReturn(false);
        assertThatThrownBy(() -> guarded.submitAnswers(token, new QuizSubmissionDto(9L, 120_000L, List.of())))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("duration");
    }
}
