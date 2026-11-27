package com.collab.server.repository.jdbc;

import com.collab.common.config.AppConfig;
import com.collab.common.dto.quiz.CreateQuestionRequest;
import com.collab.common.dto.quiz.CreateQuizRequest;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.server.config.DataSourceFactory;
import com.collab.server.config.SchemaBootstrapper;
import com.collab.server.model.FileTransferEntity;
import com.collab.server.model.LinkPreviewEntity;
import com.collab.server.repository.QuizRepository;
import com.collab.server.repository.TransactionManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JdbcRepositoriesUnitTest {

    @Mock
    private DataSource dataSource;
    @Mock
    private Connection connection;
    @Mock
    private PreparedStatement ps;
    @Mock
    private Statement stmt;
    @Mock
    private ResultSet rs;
    @Mock
    private ResultSet keysRs;

    private TransactionManager txManager;

    @BeforeEach
    void setUp() throws Exception {
        lenient().when(dataSource.getConnection()).thenReturn(connection);
        lenient().when(connection.prepareStatement(anyString())).thenReturn(ps);
        lenient().when(connection.prepareStatement(anyString(), anyInt())).thenReturn(ps);
        lenient().when(connection.createStatement()).thenReturn(stmt);
        lenient().when(ps.executeQuery()).thenReturn(rs);
        lenient().when(ps.getGeneratedKeys()).thenReturn(keysRs);
        txManager = new TransactionManager(dataSource);
    }

    @Test
    void jdbcUserAndRoomAndMessageRepos_usePreparedStatements() throws Exception {
        JdbcUserRepository userRepo = new JdbcUserRepository(dataSource);
        when(keysRs.next()).thenReturn(true);
        when(keysRs.getLong(1)).thenReturn(1L);
        var createdUser = userRepo.create("alice", "$2a$12$hash", "Alice", "MEMBER");
        assertThat(createdUser.id()).isEqualTo(1L);

        when(rs.next()).thenReturn(true, true, false);
        when(rs.getLong("id")).thenReturn(1L);
        when(rs.getString("username")).thenReturn("alice");
        when(rs.getString("password_hash")).thenReturn("$2a$12$hash");
        when(rs.getString("display_name")).thenReturn("Alice");
        when(rs.getString("role")).thenReturn("MEMBER");
        when(rs.getTimestamp("created_at")).thenReturn(Timestamp.from(Instant.now()));
        assertThat(userRepo.findByUsername("alice")).isPresent();
        assertThat(userRepo.findById(1L)).isPresent();
        assertThat(userRepo.findById(999L)).isEmpty();

        JdbcRoomRepository roomRepo = new JdbcRoomRepository(dataSource, txManager);
        var room = roomRepo.create("Lab", "Desc", 1L);
        assertThat(room.multicastIp()).isEqualTo("230.0.0.1");
        roomRepo.addMember(1L, 1L);
        roomRepo.removeMember(1L, 1L);
        verify(connection).commit();

        when(rs.next()).thenReturn(true, true, true, false, true);
        when(rs.getString("name")).thenReturn("Lab");
        when(rs.getString("description")).thenReturn("Desc");
        when(rs.getString("multicast_ip")).thenReturn("230.0.0.1");
        when(rs.getInt("multicast_port")).thenReturn(5501);
        when(rs.getLong("created_by")).thenReturn(1L);
        assertThat(roomRepo.findById(1L)).isPresent();
        assertThat(roomRepo.findByName("Lab")).isPresent();
        assertThat(roomRepo.findAll()).hasSize(1);
        assertThat(roomRepo.isMember(1L, 1L)).isTrue();

        JdbcMessageRepository msgRepo = new JdbcMessageRepository(dataSource);
        when(rs.next()).thenReturn(true, true, false, true, false);
        when(rs.getLong("room_id")).thenReturn(1L);
        when(rs.getLong("sender_id")).thenReturn(1L);
        when(rs.getString("message_type")).thenReturn("TEXT");
        when(rs.getString("content")).thenReturn("Hello");
        var msg = msgRepo.save(1L, 1L, "TEXT", "Hello");
        assertThat(msg.content()).isEqualTo("Hello");
        assertThat(msgRepo.findBefore(1L, 10L, 20)).hasSize(1);
        assertThat(msgRepo.findBefore(1L, null, 20)).hasSize(1);
    }

    @Test
    void jdbcLinkPreviewFileTransferQuizAndBootstrapper_executeCleanly() throws Exception {
        JdbcLinkPreviewRepository lpRepo = new JdbcLinkPreviewRepository(dataSource);
        Instant now = Instant.now();
        lpRepo.upsert(new LinkPreviewEntity("hash", "https://example.com", "Title", "Desc",
                "https://example.com/img.png", new byte[]{1, 2}, "text/html", now, now.plusSeconds(60)));
        verify(ps).executeUpdate();

        when(rs.next()).thenReturn(true, false);
        when(rs.getString("url_hash")).thenReturn("hash");
        when(rs.getString("normalized_url")).thenReturn("https://example.com");
        when(rs.getString("title")).thenReturn("Title");
        when(rs.getString("description")).thenReturn("Desc");
        when(rs.getString("og_image_url")).thenReturn("https://example.com/img.png");
        when(rs.getBytes("thumbnail_blob")).thenReturn(new byte[]{1, 2});
        when(rs.getString("content_type")).thenReturn("text/html");
        when(rs.getTimestamp("fetched_at")).thenReturn(Timestamp.from(now));
        when(rs.getTimestamp("expires_at")).thenReturn(Timestamp.from(now.plusSeconds(60)));
        assertThat(lpRepo.findFreshByUrlHash("hash", now)).isPresent();
        assertThat(lpRepo.findFreshByUrlHash("missing", now)).isEmpty();

        JdbcFileTransferRepository ftRepo = new JdbcFileTransferRepository(dataSource);
        ftRepo.create(new FileTransferEntity("t1", 1L, 1L, 2L, "a.bin", 100L, "0".repeat(64), "PENDING", 0L, now));
        ftRepo.updateStatus("t1", "COMPLETED", 100L, 2L);
        ftRepo.updateStatus("t1", "PAUSED", 50L, null);
        when(rs.next()).thenReturn(true, false);
        when(rs.getString("transfer_id")).thenReturn("t1");
        when(rs.getLong("room_id")).thenReturn(1L);
        when(rs.getLong("sender_id")).thenReturn(1L);
        when(rs.getLong("receiver_id")).thenReturn(0L);
        when(rs.wasNull()).thenReturn(true);
        when(rs.getString("file_name")).thenReturn("a.bin");
        when(rs.getLong("file_size")).thenReturn(100L);
        when(rs.getString("sha256_hash")).thenReturn("0".repeat(64));
        when(rs.getString("status")).thenReturn("PAUSED");
        when(rs.getLong("bytes_transferred")).thenReturn(50L);
        when(rs.getTimestamp("updated_at")).thenReturn(Timestamp.from(now));
        assertThat(ftRepo.findById("t1")).get().extracting(FileTransferEntity::receiverId).isNull();
        assertThat(ftRepo.findById("missing")).isEmpty();

        JdbcQuizRepository quizRepo = new JdbcQuizRepository(dataSource, txManager);
        when(keysRs.next()).thenReturn(true, true);
        when(keysRs.getLong(1)).thenReturn(5L, 9L);
        var quiz = quizRepo.createQuiz(new CreateQuizRequest(1L, "Quiz", "D", 60,
                List.of(new CreateQuestionRequest("Q?", List.of("A", "B"), 0, 10))), 1L);
        assertThat(quiz.id()).isEqualTo(5L);

        when(rs.next()).thenReturn(true, false, true, false, true, true, false, true, true, false);
        when(rs.getLong("id")).thenReturn(5L);
        when(rs.getLong("room_id")).thenReturn(1L);
        when(rs.getString("title")).thenReturn("Quiz");
        when(rs.getString("description")).thenReturn("D");
        when(rs.getInt("duration_sec")).thenReturn(60);
        when(rs.getLong("created_by")).thenReturn(1L);
        when(rs.getBoolean("is_active")).thenReturn(true);
        when(rs.getTimestamp("created_at")).thenReturn(Timestamp.from(now));
        when(rs.getInt(1)).thenReturn(1);
        when(rs.getLong("quiz_id")).thenReturn(5L);
        when(rs.getInt("question_order")).thenReturn(1);
        when(rs.getString("prompt")).thenReturn("Q?");
        when(rs.getString("options_json")).thenReturn("[\"A\",\"B\"]");
        when(rs.getInt("correct_index")).thenReturn(0);
        when(rs.getInt("points")).thenReturn(10);
        when(rs.getLong("user_id")).thenReturn(2L);
        when(rs.getString("username")).thenReturn("alice");
        when(rs.getString("display_name")).thenReturn("Alice");
        when(rs.getInt("score")).thenReturn(10);
        when(rs.getInt("max_score")).thenReturn(10);
        when(rs.getLong("duration_ms")).thenReturn(5000L);
        when(rs.getTimestamp("submitted_at")).thenReturn(Timestamp.from(now));

        assertThat(quizRepo.listActiveQuizzes(1L)).hasSize(1);
        assertThat(quizRepo.findQuizById(5L)).isPresent();
        assertThat(quizRepo.findQuizById(99L)).isEmpty();
        assertThat(quizRepo.countQuestions(5L)).isEqualTo(1);
        assertThat(quizRepo.findQuestionsByQuizId(5L)).hasSize(1);
        assertThat(quizRepo.hasUserSubmitted(5L, 2L)).isTrue();
        assertThat(quizRepo.findLeaderboard(5L, 10)).hasSize(1);

        var sub = quizRepo.saveSubmissionAtomic(5L, 1L, 10, 10, 5000L,
                List.of(new QuizRepository.GradedAnswer(9L, 0, true)));
        assertThat(sub.id()).isEqualTo(9L);

        when(rs.next()).thenReturn(false);
        new SchemaBootstrapper(dataSource).migrate();
        verify(stmt, org.mockito.Mockito.atLeast(10)).execute(anyString());
    }

    @Test
    void jdbcRepositories_handleConflictsSqlExceptionsAndTransactionRollback() throws Exception {
        JdbcUserRepository userRepo = new JdbcUserRepository(dataSource);
        JdbcRoomRepository roomRepo = new JdbcRoomRepository(dataSource, txManager);
        JdbcQuizRepository quizRepo = new JdbcQuizRepository(dataSource, txManager);
        JdbcFileTransferRepository ftRepo = new JdbcFileTransferRepository(dataSource);
        JdbcLinkPreviewRepository lpRepo = new JdbcLinkPreviewRepository(dataSource);
        JdbcMessageRepository msgRepo = new JdbcMessageRepository(dataSource);

        // Unique constraint (SQLState 23000) maps cleanly to CONFLICT
        doThrow(new SQLException("Duplicate entry", "23000")).when(ps).executeUpdate();
        assertThatThrownBy(() -> userRepo.create("dup", "h", "Dup", "MEMBER"))
                .isInstanceOf(CollabException.class)
                .extracting(e -> ((CollabException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
        assertThatThrownBy(() -> roomRepo.create("dup", "d", 1L))
                .isInstanceOf(CollabException.class)
                .extracting(e -> ((CollabException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);
        verify(connection).rollback();

        assertThatThrownBy(() -> quizRepo.saveSubmissionAtomic(1L, 1L, 10, 10, 100L, List.of()))
                .isInstanceOf(CollabException.class)
                .extracting(e -> ((CollabException) e).getErrorCode())
                .isEqualTo(ErrorCode.CONFLICT);

        // Generic SQLException wraps as INTERNAL_ERROR
        doThrow(new SQLException("DB down", "08001")).when(ps).executeQuery();
        assertThatThrownBy(() -> userRepo.findByUsername("a")).isInstanceOf(CollabException.class);
        assertThatThrownBy(() -> roomRepo.findAll()).isInstanceOf(CollabException.class);
        assertThatThrownBy(() -> msgRepo.findBefore(1L, null, 10)).isInstanceOf(CollabException.class);
        assertThatThrownBy(() -> lpRepo.findFreshByUrlHash("h", Instant.now())).isInstanceOf(CollabException.class);
        assertThatThrownBy(() -> ftRepo.findById("t1")).isInstanceOf(CollabException.class);
        assertThatThrownBy(() -> quizRepo.listActiveQuizzes(null)).isInstanceOf(CollabException.class);
        assertThatThrownBy(() -> quizRepo.findLeaderboard(1L, 5)).isInstanceOf(CollabException.class);

        // DataSourceFactory rejects bad JDBC URL without blocking
        AppConfig badCfg = new AppConfig(Map.of(
                "DB_URL", "jdbc:invalid:mysql://bad",
                "DB_USER", "u",
                "DB_PASSWORD", "p"
        ));
        assertThatThrownBy(() -> DataSourceFactory.create(badCfg)).isInstanceOf(RuntimeException.class);
    }
}
