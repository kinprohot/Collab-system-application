package com.collab.server.repository.jdbc;

import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.server.model.MessageEntity;
import com.collab.server.repository.MessageRepository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class JdbcMessageRepository implements MessageRepository {

    private static final String SQL_FIND_LATEST = """
            SELECT m.id, m.room_id, m.sender_id, u.username, u.display_name, m.message_type, m.content, m.created_at
            FROM messages m
            JOIN users u ON u.id = m.sender_id
            WHERE m.room_id = ?
            ORDER BY m.id DESC
            LIMIT ?
            """;
    private static final String SQL_FIND_BEFORE = """
            SELECT m.id, m.room_id, m.sender_id, u.username, u.display_name, m.message_type, m.content, m.created_at
            FROM messages m
            JOIN users u ON u.id = m.sender_id
            WHERE m.room_id = ? AND m.id < ?
            ORDER BY m.id DESC
            LIMIT ?
            """;

    private final DataSource dataSource;

    public JdbcMessageRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public MessageEntity save(long roomId, long senderId, String messageType, String content) {
        String insertSql = "INSERT INTO messages (room_id, sender_id, message_type, content) VALUES (?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, roomId);
            ps.setLong(2, senderId);
            ps.setString(3, messageType);
            ps.setString(4, content);
            ps.executeUpdate();
            long msgId;
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new CollabException(ErrorCode.INTERNAL_ERROR, "Missing generated message ID");
                }
                msgId = keys.getLong(1);
            }
            return findById(conn, msgId);
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to persist chat message", ex);
        }
    }

    @Override
    public List<MessageEntity> findBefore(long roomId, Long beforeMessageId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 100));
        List<MessageEntity> list = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = beforeMessageId == null
                     ? prepareLatest(conn, roomId, safeLimit)
                     : prepareBefore(conn, roomId, beforeMessageId, safeLimit);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
            Collections.reverse(list); // chronological oldest -> newest
            return list;
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to query chat history", ex);
        }
    }

    private static PreparedStatement prepareLatest(Connection conn, long roomId, int limit) throws SQLException {
        PreparedStatement ps = conn.prepareStatement(SQL_FIND_LATEST);
        ps.setLong(1, roomId);
        ps.setInt(2, limit);
        return ps;
    }

    private static PreparedStatement prepareBefore(Connection conn, long roomId, long beforeId, int limit)
            throws SQLException {
        PreparedStatement ps = conn.prepareStatement(SQL_FIND_BEFORE);
        ps.setLong(1, roomId);
        ps.setLong(2, beforeId);
        ps.setInt(3, limit);
        return ps;
    }

    @Override
    public boolean existsInRoom(long messageId, long roomId) {
        String sql = "SELECT 1 FROM messages WHERE id = ? AND room_id = ? LIMIT 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, messageId);
            ps.setLong(2, roomId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to verify message room", ex);
        }
    }

    private static MessageEntity findById(Connection conn, long msgId) throws SQLException {
        String sql = """
                SELECT m.id, m.room_id, m.sender_id, u.username, u.display_name, m.message_type, m.content, m.created_at
                FROM messages m
                JOIN users u ON u.id = m.sender_id
                WHERE m.id = ?
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, msgId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new CollabException(ErrorCode.NOT_FOUND, "Message missing after insert: " + msgId);
                }
                return mapRow(rs);
            }
        }
    }

    private static MessageEntity mapRow(ResultSet rs) throws SQLException {
        Timestamp ts = rs.getTimestamp("created_at");
        return new MessageEntity(
                rs.getLong("id"),
                rs.getLong("room_id"),
                rs.getLong("sender_id"),
                rs.getString("username"),
                rs.getString("display_name"),
                rs.getString("message_type"),
                rs.getString("content"),
                ts != null ? ts.toInstant() : Instant.now()
        );
    }
}
