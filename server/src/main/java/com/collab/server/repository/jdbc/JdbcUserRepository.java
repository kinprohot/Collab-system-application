package com.collab.server.repository.jdbc;

import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.server.model.UserEntity;
import com.collab.server.repository.UserRepository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public final class JdbcUserRepository implements UserRepository {

    private final DataSource dataSource;

    public JdbcUserRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public Optional<UserEntity> findByUsername(String username) {
        String sql = "SELECT id, username, password_hash, display_name, role, created_at FROM users WHERE username = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to query user", ex);
        }
    }

    @Override
    public Optional<UserEntity> findById(long userId) {
        String sql = "SELECT id, username, password_hash, display_name, role, created_at FROM users WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to query user by id", ex);
        }
    }

    @Override
    public UserEntity create(String username, String passwordHash, String displayName, String role) {
        String sql = "INSERT INTO users (username, password_hash, display_name, role) VALUES (?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, username);
            ps.setString(2, passwordHash);
            ps.setString(3, displayName);
            ps.setString(4, role);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new CollabException(ErrorCode.INTERNAL_ERROR, "Missing generated user ID");
                }
                long id = keys.getLong(1);
                return new UserEntity(id, username, passwordHash, displayName, role, Instant.now());
            }
        } catch (SQLException ex) {
            if ("23000".equals(ex.getSQLState())) {
                throw new CollabException(ErrorCode.CONFLICT, "Username already exists");
            }
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to create user", ex);
        }
    }

    private static UserEntity mapRow(ResultSet rs) throws SQLException {
        Timestamp ts = rs.getTimestamp("created_at");
        return new UserEntity(
                rs.getLong("id"),
                rs.getString("username"),
                rs.getString("password_hash"),
                rs.getString("display_name"),
                rs.getString("role"),
                ts != null ? ts.toInstant() : Instant.now()
        );
    }
}
