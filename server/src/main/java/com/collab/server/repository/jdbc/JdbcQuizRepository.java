package com.collab.server.repository.jdbc;

import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.protocol.tcp.JsonCodec;
import com.collab.server.model.QuizEntity;
import com.collab.server.model.QuizQuestionEntity;
import com.collab.server.model.QuizSubmissionEntity;
import com.collab.server.repository.QuizRepository;
import com.collab.server.repository.TransactionManager;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class JdbcQuizRepository implements QuizRepository {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String SQL_LIST_ALL_ACTIVE =
            "SELECT id, room_id, title, description, duration_sec, created_by, is_active, created_at "
                    + "FROM quizzes WHERE is_active = 1 ORDER BY id DESC LIMIT 100";
    private static final String SQL_LIST_ROOM_ACTIVE =
            "SELECT id, room_id, title, description, duration_sec, created_by, is_active, created_at "
                    + "FROM quizzes WHERE is_active = 1 AND (room_id = ? OR room_id IS NULL) "
                    + "ORDER BY id DESC LIMIT 100";
    private final DataSource dataSource;
    private final TransactionManager txManager;

    public JdbcQuizRepository(DataSource dataSource, TransactionManager txManager) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.txManager = Objects.requireNonNull(txManager, "txManager");
    }

    @Override
    public List<QuizEntity> listActiveQuizzes(Long roomId) {
        List<QuizEntity> list = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = roomId == null
                     ? conn.prepareStatement(SQL_LIST_ALL_ACTIVE)
                     : prepareRoomActive(conn, roomId);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapQuiz(rs));
            }
            return list;
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to list active quizzes", ex);
        }
    }

    private static PreparedStatement prepareRoomActive(Connection conn, long roomId) throws SQLException {
        PreparedStatement ps = conn.prepareStatement(SQL_LIST_ROOM_ACTIVE);
        ps.setLong(1, roomId);
        return ps;
    }

    @Override
    public int countQuestions(long quizId) {
        String sql = "SELECT COUNT(*) FROM quiz_questions WHERE quiz_id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, quizId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to count quiz questions", ex);
        }
    }

    @Override
    public Optional<QuizEntity> findQuizById(long quizId) {
        String sql = "SELECT id, room_id, title, description, duration_sec, created_by, is_active, created_at "
                + "FROM quizzes WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, quizId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapQuiz(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to load quiz", ex);
        }
    }

    @Override
    public List<QuizQuestionEntity> findQuestionsByQuizId(long quizId) {
        String sql = """
                SELECT id, quiz_id, question_order, prompt, options_json, correct_index, points
                FROM quiz_questions
                WHERE quiz_id = ?
                ORDER BY question_order ASC
                """;
        List<QuizQuestionEntity> questions = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, quizId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    List<String> opts = parseOptions(rs.getString("options_json"));
                    questions.add(new QuizQuestionEntity(
                            rs.getLong("id"),
                            rs.getLong("quiz_id"),
                            rs.getInt("question_order"),
                            rs.getString("prompt"),
                            opts,
                            rs.getInt("correct_index"),
                            rs.getInt("points")
                    ));
                }
            }
            return questions;
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to load quiz questions", ex);
        }
    }

    @Override
    public QuizEntity createQuiz(CreateQuizRequest request, long createdBy) {
        return txManager.inTransaction(conn -> {
            String insertQuiz = "INSERT INTO quizzes (room_id, title, description, duration_sec, created_by) "
                    + "VALUES (?, ?, ?, ?, ?)";
            long quizId;
            try (PreparedStatement ps = conn.prepareStatement(insertQuiz, Statement.RETURN_GENERATED_KEYS)) {
                if (request.roomId() == null) {
                    ps.setNull(1, Types.BIGINT);
                } else {
                    ps.setLong(1, request.roomId());
                }
                ps.setString(2, request.title());
                ps.setString(3, request.description() == null ? "" : request.description());
                ps.setInt(4, request.durationSec());
                ps.setLong(5, createdBy);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new CollabException(ErrorCode.INTERNAL_ERROR, "Missing quiz ID");
                    }
                    quizId = keys.getLong(1);
                }
            }

            String insertQuestion = """
                    INSERT INTO quiz_questions (quiz_id, question_order, prompt, options_json, correct_index, points)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """;
            try (PreparedStatement qps = conn.prepareStatement(insertQuestion)) {
                int order = 1;
                for (CreateQuestionRequest q : request.questions()) {
                    qps.setLong(1, quizId);
                    qps.setInt(2, order++);
                    qps.setString(3, q.prompt());
                    qps.setString(4, JsonCodec.toJson(q.options()));
                    qps.setInt(5, q.correctIndex());
                    qps.setInt(6, q.points());
                    qps.addBatch();
                }
                qps.executeBatch();
            }
            return new QuizEntity(quizId, request.roomId(), request.title(),
                    request.description() == null ? "" : request.description(),
                    request.durationSec(), createdBy, true, Instant.now());
        });
    }

    @Override
    public boolean hasUserSubmitted(long quizId, long userId) {
        String sql = "SELECT 1 FROM quiz_submissions WHERE quiz_id = ? AND user_id = ? LIMIT 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, quizId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to verify submission state", ex);
        }
    }

    @Override
    public QuizSubmissionEntity saveSubmissionAtomic(long quizId, long userId, int score, int maxScore,
                                                     long durationMs, List<GradedAnswer> answers) {
        return txManager.inTransaction(conn -> {
            String insertSub = """
                    INSERT INTO quiz_submissions (quiz_id, user_id, score, max_score, duration_ms)
                    VALUES (?, ?, ?, ?, ?)
                    """;
            long submissionId;
            try (PreparedStatement ps = conn.prepareStatement(insertSub, Statement.RETURN_GENERATED_KEYS)) {
                ps.setLong(1, quizId);
                ps.setLong(2, userId);
                ps.setInt(3, score);
                ps.setInt(4, maxScore);
                ps.setLong(5, durationMs);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new CollabException(ErrorCode.INTERNAL_ERROR, "Missing submission ID");
                    }
                    submissionId = keys.getLong(1);
                }
            } catch (SQLException ex) {
                if ("23000".equals(ex.getSQLState())) {
                    throw new CollabException(ErrorCode.CONFLICT, "You have already submitted this quiz");
                }
                throw ex;
            }

            String insertAns = """
                    INSERT INTO quiz_answers (submission_id, question_id, selected_index, is_correct)
                    VALUES (?, ?, ?, ?)
                    """;
            try (PreparedStatement aps = conn.prepareStatement(insertAns)) {
                for (GradedAnswer a : answers) {
                    aps.setLong(1, submissionId);
                    aps.setLong(2, a.questionId());
                    aps.setInt(3, a.selectedIndex());
                    aps.setBoolean(4, a.correct());
                    aps.addBatch();
                }
                aps.executeBatch();
            }
            return new QuizSubmissionEntity(submissionId, quizId, userId, "", "", score, maxScore,
                    durationMs, Instant.now());
        });
    }

    @Override
    public List<QuizSubmissionEntity> findLeaderboard(long quizId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        String sql = """
                SELECT s.id, s.quiz_id, s.user_id, u.username, u.display_name,
                       s.score, s.max_score, s.duration_ms, s.submitted_at
                FROM quiz_submissions s
                JOIN users u ON u.id = s.user_id
                WHERE s.quiz_id = ?
                ORDER BY s.score DESC, s.duration_ms ASC, s.submitted_at ASC
                LIMIT ?
                """;
        List<QuizSubmissionEntity> rows = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, quizId);
            ps.setInt(2, safeLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp("submitted_at");
                    rows.add(new QuizSubmissionEntity(
                            rs.getLong("id"),
                            rs.getLong("quiz_id"),
                            rs.getLong("user_id"),
                            rs.getString("username"),
                            rs.getString("display_name"),
                            rs.getInt("score"),
                            rs.getInt("max_score"),
                            rs.getLong("duration_ms"),
                            ts != null ? ts.toInstant() : Instant.now()
                    ));
                }
            }
            return rows;
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to query quiz leaderboard", ex);
        }
    }

    private static QuizEntity mapQuiz(ResultSet rs) throws SQLException {
        long rId = rs.getLong("room_id");
        Long roomId = rs.wasNull() ? null : rId;
        Timestamp ts = rs.getTimestamp("created_at");
        return new QuizEntity(
                rs.getLong("id"),
                roomId,
                rs.getString("title"),
                rs.getString("description"),
                rs.getInt("duration_sec"),
                rs.getLong("created_by"),
                rs.getBoolean("is_active"),
                ts != null ? ts.toInstant() : Instant.now()
        );
    }

    private static List<String> parseOptions(String json) {
        try {
            return JSON.readValue(json, new TypeReference<>() {
            });
        } catch (Exception ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Corrupt quiz options JSON", ex);
        }
    }
}
