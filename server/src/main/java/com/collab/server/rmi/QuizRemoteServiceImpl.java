package com.collab.server.rmi;

import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import com.collab.common.exception.CollabException;
import com.collab.common.rmi.QuizRemoteService;
import com.collab.common.rmi.RmiFilterFactory;
import com.collab.server.service.QuizService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * RMI remote endpoint delegating quiz operations to {@link QuizService} with strict deserialization filtering
 * and sanitized remote exceptions (no internal stack frames sent over JRMP).
 */
public final class QuizRemoteServiceImpl implements QuizRemoteService {

    private static final Logger log = LoggerFactory.getLogger(QuizRemoteServiceImpl.class);

    private final QuizService quizService;

    public QuizRemoteServiceImpl(QuizService quizService) {
        this.quizService = Objects.requireNonNull(quizService, "quizService");
    }

    public static QuizRemoteService export(QuizRemoteServiceImpl impl, int objectPort) throws RemoteException {
        return (QuizRemoteService) UnicastRemoteObject.exportObject(
                impl, objectPort, null, null, RmiFilterFactory.createStrictQuizFilter());
    }

    @Override
    public List<QuizSummaryDto> listActiveQuizzes(String sessionToken, Long roomId) throws RemoteException {
        return invokeSafely("listActiveQuizzes", () -> quizService.listActiveQuizzes(sessionToken, roomId));
    }

    @Override
    public QuizSummaryDto createQuiz(String sessionToken, CreateQuizRequest request) throws RemoteException {
        return invokeSafely("createQuiz", () -> quizService.createQuiz(sessionToken, request));
    }

    @Override
    public QuizDetailDto startQuizAttempt(String sessionToken, long quizId) throws RemoteException {
        return invokeSafely("startQuizAttempt", () -> quizService.startQuizAttempt(sessionToken, quizId));
    }

    @Override
    public QuizResultDto submitAnswers(String sessionToken, QuizSubmissionDto submission) throws RemoteException {
        return invokeSafely("submitAnswers", () -> quizService.submitAnswers(sessionToken, submission));
    }

    @Override
    public List<LeaderboardEntryDto> getLeaderboard(String sessionToken, long quizId, int limit)
            throws RemoteException {
        return invokeSafely("getLeaderboard", () -> quizService.getLeaderboard(sessionToken, quizId, limit));
    }

    private static <T> T invokeSafely(String op, Supplier<T> action) throws RemoteException {
        try {
            return action.get();
        } catch (CollabException ex) {
            throw sanitizedRemoteException(ex.getErrorCode() + ": " + ex.getMessage());
        } catch (RuntimeException ex) {
            log.error("RMI {} error", op, ex);
            throw sanitizedRemoteException("Quiz service error");
        }
    }

    private static RemoteException sanitizedRemoteException(String message) {
        RemoteException ex = new RemoteException(message);
        ex.setStackTrace(new StackTraceElement[0]);
        return ex;
    }
}
