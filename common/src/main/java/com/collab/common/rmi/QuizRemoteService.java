package com.collab.common.rmi;

import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.dto.quiz.LeaderboardEntryDto;
import com.collab.common.dto.quiz.QuizDetailDto;
import com.collab.common.dto.quiz.QuizResultDto;
import com.collab.common.dto.quiz.QuizSubmissionDto;
import com.collab.common.dto.quiz.QuizSummaryDto;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/**
 * Remote RMI contract for the decoupled Quick Quiz service.
 */
public interface QuizRemoteService extends Remote {

    String BINDING_NAME = "CollabQuizService";

    List<QuizSummaryDto> listActiveQuizzes(String sessionToken, Long roomId) throws RemoteException;

    QuizSummaryDto createQuiz(String sessionToken, CreateQuizRequest request) throws RemoteException;

    QuizDetailDto startQuizAttempt(String sessionToken, long quizId) throws RemoteException;

    QuizResultDto submitAnswers(String sessionToken, QuizSubmissionDto submission) throws RemoteException;

    List<LeaderboardEntryDto> getLeaderboard(String sessionToken, long quizId, int limit) throws RemoteException;
}
