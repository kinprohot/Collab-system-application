package com.collab.server.integration;

import com.collab.common.crypto.HmacTokenService;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuizAnswerDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import com.collab.common.rmi.QuizRemoteService;
import com.collab.common.rmi.RmiFilterFactory;
import com.collab.server.rmi.QuizRemoteServiceImpl;
import com.collab.server.service.QuizService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.ServerSocket;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class QuizRmiLoopbackIT {

    private Registry registry;
    private QuizRemoteServiceImpl impl;

    @AfterEach
    void tearDown() throws Exception {
        if (impl != null) {
            UnicastRemoteObject.unexportObject(impl, true);
        }
        if (registry != null) {
            UnicastRemoteObject.unexportObject(registry, true);
        }
    }

    @Test
    void rmiQuizFlow_createStartGradeAndLeaderboard() throws Exception {
        RmiFilterFactory.installJvmGlobalQuizFilters();
        System.setProperty("java.rmi.server.hostname", "127.0.0.1");

        int registryPort;
        try (ServerSocket ss = new ServerSocket(0)) {
            registryPort = ss.getLocalPort();
        }

        var userRepo = new InMemoryTestRepos.MemUserRepo();
        var teacher = userRepo.create("teacher1", "hash", "Prof. Minh", "TEACHER");
        var alice = userRepo.create("alice", "hash", "Alice", "MEMBER");

        HmacTokenService tokenService = new HmacTokenService("0123456789abcdef0123456789abcdef");
        QuizService quizService = new QuizService(new InMemoryTestRepos.MemQuizRepo(userRepo), tokenService);

        impl = new QuizRemoteServiceImpl(quizService);
        QuizRemoteService stub = QuizRemoteServiceImpl.export(impl, 0);
        registry = LocateRegistry.createRegistry(registryPort);
        registry.rebind(QuizRemoteService.BINDING_NAME, stub);

        Registry clientReg = LocateRegistry.getRegistry("127.0.0.1", registryPort);
        QuizRemoteService client = (QuizRemoteService) clientReg.lookup(QuizRemoteService.BINDING_NAME);

        String teacherTok = tokenService.issueToken(teacher.id(), teacher.username(), "TEACHER", Duration.ofHours(1));
        String aliceTok = tokenService.issueToken(alice.id(), alice.username(), "MEMBER", Duration.ofHours(1));

        QuizSummaryDto created = client.createQuiz(teacherTok, new CreateQuizRequest(
                1L, "Java Network Quiz", "TCP, UDP, RMI", 120,
                List.of(
                        new CreateQuestionRequest("UDP max practical payload?", List.of("1200B", "10MB"), 0, 10),
                        new CreateQuestionRequest("RMI default port?", List.of("80", "1099"), 1, 10)
                )));

        assertThat(client.listActiveQuizzes(aliceTok, 1L)).hasSize(1);

        QuizDetailDto attempt = client.startQuizAttempt(aliceTok, created.id());
        assertThat(attempt.questions()).hasSize(2);

        QuizResultDto result = client.submitAnswers(aliceTok, new QuizSubmissionDto(
                created.id(), 8200L,
                List.of(
                        new QuizAnswerDto(attempt.questions().get(0).id(), 0),
                        new QuizAnswerDto(attempt.questions().get(1).id(), 1)
                )));
        assertThat(result.score()).isEqualTo(20);
        assertThat(result.correctCount()).isEqualTo(2);

        List<LeaderboardEntryDto> board = client.getLeaderboard(aliceTok, created.id(), 10);
        assertThat(board).hasSize(1);
        assertThat(board.get(0).username()).isEqualTo("alice");
        assertThat(board.get(0).rank()).isEqualTo(1);

        assertThatThrownBy(() -> client.listActiveQuizzes("invalid.token", 1L))
                .isInstanceOf(RemoteException.class);
    }
}
