package com.collab.client.net.rmi;

import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;
import com.collab.common.rmi.QuizRemoteService;
import com.collab.common.rmi.RmiFilterFactory;

import java.rmi.NotBoundException;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.util.List;

/**
 * Client adapter connecting to the standalone Java RMI Quiz service with bounded timeouts
 * and automatic stub invalidation on transport errors.
 */
public final class QuizRmiClientAdapter {

    private final String host;
    private final int registryPort;
    private volatile QuizRemoteService cachedStub;

    public QuizRmiClientAdapter(String host, int registryPort) {
        this.host = host;
        this.registryPort = registryPort;
        System.setProperty("sun.rmi.transport.tcp.responseTimeout", "8000");
        RmiFilterFactory.installJvmGlobalQuizFilters();
    }

    private synchronized QuizRemoteService getService() throws RemoteException {
        if (cachedStub == null) {
            try {
                Registry registry = LocateRegistry.getRegistry(host, registryPort);
                cachedStub = (QuizRemoteService) registry.lookup(QuizRemoteService.BINDING_NAME);
            } catch (NotBoundException ex) {
                throw new RemoteException("Quiz service is not bound on " + host + ":" + registryPort, ex);
            }
        }
        return cachedStub;
    }

    public synchronized void resetConnection() {
        this.cachedStub = null;
    }

    public List<QuizSummaryDto> listActiveQuizzes(String sessionToken, Long roomId) throws RemoteException {
        return invokeWithReset(s -> s.listActiveQuizzes(sessionToken, roomId));
    }

    public QuizSummaryDto createQuiz(String sessionToken, CreateQuizRequest req) throws RemoteException {
        return invokeWithReset(s -> s.createQuiz(sessionToken, req));
    }

    public QuizDetailDto startAttempt(String sessionToken, long quizId) throws RemoteException {
        return invokeWithReset(s -> s.startQuizAttempt(sessionToken, quizId));
    }

    public QuizResultDto submitAnswers(String sessionToken, QuizSubmissionDto submission) throws RemoteException {
        return invokeWithReset(s -> s.submitAnswers(sessionToken, submission));
    }

    public List<LeaderboardEntryDto> getLeaderboard(String sessionToken, long quizId, int limit)
            throws RemoteException {
        return invokeWithReset(s -> s.getLeaderboard(sessionToken, quizId, limit));
    }

    private <T> T invokeWithReset(RmiCall<T> call) throws RemoteException {
        try {
            return call.execute(getService());
        } catch (RemoteException ex) {
            resetConnection();
            throw ex;
        }
    }

    @FunctionalInterface
    private interface RmiCall<T> {
        T execute(QuizRemoteService service) throws RemoteException;
    }
}
