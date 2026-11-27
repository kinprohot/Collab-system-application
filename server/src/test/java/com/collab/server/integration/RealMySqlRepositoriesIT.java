package com.collab.server.integration;

import com.collab.common.config.AppConfig;
import com.collab.common.config.AppConfigLoader;
import com.collab.common.crypto.Sha256Util;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.server.config.DataSourceFactory;
import com.collab.server.config.SchemaBootstrapper;
import com.collab.server.model.FileTransferEntity;
import com.collab.server.model.LinkPreviewEntity;
import com.collab.server.model.MessageEntity;
import com.collab.server.model.QuizEntity;
import com.collab.server.model.QuizQuestionEntity;
import com.collab.server.model.RoomEntity;
import com.collab.server.model.UserEntity;
import com.collab.server.repository.QuizRepository;
import com.collab.server.repository.TransactionManager;
import com.collab.server.repository.jdbc.JdbcFileTransferRepository;
import com.collab.server.repository.jdbc.JdbcLinkPreviewRepository;
import com.collab.server.repository.jdbc.JdbcMessageRepository;
import com.collab.server.repository.jdbc.JdbcQuizRepository;
import com.collab.server.repository.jdbc.JdbcRoomRepository;
import com.collab.server.repository.jdbc.JdbcUserRepository;
import com.collab.server.service.PasswordService;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Integration tests against a live MySQL 8.0 database instance (excluded from default builds).
 * Run with: {@code mvn verify -Pmysql-it -DDB_URL=... -DDB_USER=... -DDB_PASSWORD=...}
 * or via {@code scripts/run-mysql-it.ps1} / {@code scripts/run-mysql-it.sh}.
 */
@Tag("mysql-it")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RealMySqlRepositoriesIT {

    private HikariDataSource dataSource;
    private TransactionManager txManager;

    private Long createdUserId;
    private Long secondUserId;
    private Long createdRoomId;
    private Long createdQuizId;
    private String createdPreviewHash;
    private String createdTransferId;

    @BeforeAll
    void setUpDatabase() {
        AppConfig base = AppConfigLoader.loadDefault(null);
        Map<String, String> merged = new LinkedHashMap<>();
        merged.put("DB_URL", resolveSetting("DB_URL", base));
        merged.put("DB_USER", resolveSetting("DB_USER", base));
        merged.put("DB_PASSWORD", resolveSetting("DB_PASSWORD", base));
        merged.put("DB_POOL_MAX", base.getString("DB_POOL_MAX", "5"));

        AppConfig cfg = new AppConfig(merged);
        dataSource = DataSourceFactory.create(cfg);
        txManager = new TransactionManager(dataSource);

        // Execute twice to verify idempotent migration + SHA-256 verification on MySQL 8.0
        SchemaBootstrapper bootstrapper = new SchemaBootstrapper(dataSource);
        bootstrapper.migrate();
        bootstrapper.migrate();
    }

    @AfterAll
    void cleanUpDatabase() {
        if (dataSource == null) {
            return;
        }
        try (Connection conn = dataSource.getConnection()) {
            if (createdTransferId != null) {
                deleteByString(conn, "DELETE FROM file_transfers WHERE transfer_id = ?", createdTransferId);
            }
            if (createdPreviewHash != null) {
                deleteByString(conn, "DELETE FROM link_previews WHERE url_hash = ?", createdPreviewHash);
            }
            if (createdQuizId != null) {
                deleteByLong(conn, "DELETE FROM quizzes WHERE id = ?", createdQuizId);
            }
            if (createdRoomId != null) {
                deleteByLong(conn, "DELETE FROM messages WHERE room_id = ?", createdRoomId);
                deleteByLong(conn, "DELETE FROM rooms WHERE id = ?", createdRoomId);
            }
            if (createdUserId != null) {
                deleteByLong(conn, "DELETE FROM users WHERE id = ?", createdUserId);
            }
            if (secondUserId != null) {
                deleteByLong(conn, "DELETE FROM users WHERE id = ?", secondUserId);
            }
        } catch (Exception ignored) {
        } finally {
            dataSource.close();
        }
    }

    @Test
    void jdbcRepositories_endToEndCrudConstraintsAndTransactionsOnMySql() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        JdbcUserRepository userRepo = new JdbcUserRepository(dataSource);
        JdbcRoomRepository roomRepo = new JdbcRoomRepository(dataSource, txManager);
        JdbcMessageRepository msgRepo = new JdbcMessageRepository(dataSource);
        JdbcLinkPreviewRepository lpRepo = new JdbcLinkPreviewRepository(dataSource);
        JdbcFileTransferRepository ftRepo = new JdbcFileTransferRepository(dataSource);
        JdbcQuizRepository quizRepo = new JdbcQuizRepository(dataSource, txManager);

        // 1. Users + BCrypt + Unique constraint (SQLState 23000 -> CONFLICT)
        PasswordService pw = new PasswordService(4);
        UserEntity user1 = userRepo.create("it_teacher_" + suffix, pw.hash("Pass1234!"), "IT Teacher", "TEACHER");
        createdUserId = user1.id();
        UserEntity user2 = userRepo.create("it_student_" + suffix, pw.hash("Pass1234!"), "IT Student", "MEMBER");
        secondUserId = user2.id();

        assertThat(userRepo.findByUsername(user1.username())).isPresent();
        assertThat(userRepo.findById(user1.id())).get().extracting(UserEntity::role).isEqualTo("TEACHER");
        assertThatThrownBy(() -> userRepo.create(user1.username(), "hash", "Dup", "MEMBER"))
                .isInstanceOf(CollabException.class)
                .extracting(e -> ((CollabException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        // 2. Rooms + multicast update inside transaction + membership
        RoomEntity room = roomRepo.create("IT Room " + suffix, "MySQL IT verification", user1.id());
        createdRoomId = room.id();
        assertThat(room.multicastIp()).startsWith("230.0.");
        assertThat(room.multicastPort()).isGreaterThan(5500);
        roomRepo.addMember(room.id(), user1.id());
        roomRepo.addMember(room.id(), user2.id());
        assertThat(roomRepo.isMember(room.id(), user2.id())).isTrue();
        roomRepo.removeMember(room.id(), user2.id());
        assertThat(roomRepo.isMember(room.id(), user2.id())).isFalse();
        assertThatThrownBy(() -> roomRepo.create(room.name(), "Dup", user1.id()))
                .isInstanceOf(CollabException.class)
                .extracting(e -> ((CollabException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        // 3. Chat messages + cursor pagination (oldest -> newest)
        MessageEntity m1 = msgRepo.save(room.id(), user1.id(), "TEXT", "First MySQL message");
        MessageEntity m2 = msgRepo.save(room.id(), user2.id(), "TEXT", "Second MySQL message");
        assertThat(msgRepo.existsInRoom(m1.id(), room.id())).isTrue();
        List<MessageEntity> page1 = msgRepo.findBefore(room.id(), null, 1);
        assertThat(page1).hasSize(1);
        assertThat(page1.get(0).id()).isEqualTo(m2.id());
        List<MessageEntity> page2 = msgRepo.findBefore(room.id(), m2.id(), 10);
        assertThat(page2).extracting(MessageEntity::content).containsExactly("First MySQL message");

        // 4. LinkPreview MySQL 8.0 row-alias upsert
        String previewUrl = "https://example.org/mysql-it/" + suffix;
        createdPreviewHash = Sha256Util.sha256Hex(previewUrl);
        Instant now = Instant.now();
        lpRepo.upsert(new LinkPreviewEntity(createdPreviewHash, previewUrl, "Initial Title", "Desc",
                null, new byte[]{1, 2, 3}, "text/html", now, now.plusSeconds(3600)));
        lpRepo.upsert(new LinkPreviewEntity(createdPreviewHash, previewUrl, "Updated Title", "Desc2",
                null, new byte[]{4, 5}, "text/html", now, now.plusSeconds(3600)));
        assertThat(lpRepo.findFreshByUrlHash(createdPreviewHash, now))
                .get()
                .extracting(LinkPreviewEntity::title)
                .isEqualTo("Updated Title");

        // 5. FileTransfers persistence & status transitions
        createdTransferId = UUID.randomUUID().toString();
        String sha = Sha256Util.sha256Hex("file-" + suffix);
        ftRepo.create(new FileTransferEntity(
                createdTransferId, room.id(), user1.id(), null, "demo.bin", 4096L, sha, "PENDING", 0L, now));
        ftRepo.updateStatus(createdTransferId, "COMPLETED", 4096L, user2.id());
        assertThat(ftRepo.findById(createdTransferId))
                .get()
                .satisfies(ft -> {
                    assertThat(ft.status()).isEqualTo("COMPLETED");
                    assertThat(ft.receiverId()).isEqualTo(user2.id());
                    assertThat(ft.bytesTransferred()).isEqualTo(4096L);
                });

        // 6. Quiz + atomic submission + unique per-user constraint + leaderboard
        QuizEntity quiz = quizRepo.createQuiz(new CreateQuizRequest(
                room.id(), "MySQL IT Quiz " + suffix, "Verify JSON & FK", 120,
                List.of(new CreateQuestionRequest("1 + 1 = ?", List.of("1", "2", "3"), 1, 10))), user1.id());
        createdQuizId = quiz.id();
        List<QuizQuestionEntity> questions = quizRepo.findQuestionsByQuizId(quiz.id());
        assertThat(questions).hasSize(1);
        assertThat(quizRepo.countQuestions(quiz.id())).isEqualTo(1);

        var sub = quizRepo.saveSubmissionAtomic(quiz.id(), user2.id(), 10, 10, 1234L,
                List.of(new QuizRepository.GradedAnswer(questions.get(0).id(), 1, true)));
        assertThat(sub.score()).isEqualTo(10);
        assertThat(quizRepo.hasUserSubmitted(quiz.id(), user2.id())).isTrue();
        assertThat(quizRepo.findLeaderboard(quiz.id(), 10)).hasSize(1);
        assertThatThrownBy(() -> quizRepo.saveSubmissionAtomic(quiz.id(), user2.id(), 10, 10, 1500L, List.of()))
                .isInstanceOf(CollabException.class)
                .extracting(e -> ((CollabException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    private static String resolveSetting(String key, AppConfig fallback) {
        String sys = System.getProperty(key);
        if (sys != null && !sys.isBlank() && !sys.startsWith("${")) {
            return sys.trim();
        }
        return fallback.getRequired(key);
    }

    private static void deleteByLong(Connection conn, String sql, long id) {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (Exception ignored) {
        }
    }

    private static void deleteByString(Connection conn, String sql, String id) {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, id);
            ps.executeUpdate();
        } catch (Exception ignored) {
        }
    }
}
