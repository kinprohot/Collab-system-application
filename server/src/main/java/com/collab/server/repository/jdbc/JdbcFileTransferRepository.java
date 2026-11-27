package com.collab.server.repository.jdbc;

import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.server.model.FileTransferEntity;
import com.collab.server.repository.FileTransferRepository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public final class JdbcFileTransferRepository implements FileTransferRepository {

    private final DataSource dataSource;

    public JdbcFileTransferRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public void create(FileTransferEntity entity) {
        String sql = """
                INSERT INTO file_transfers
                    (transfer_id, room_id, sender_id, receiver_id, file_name, file_size, sha256_hash, status, bytes_transferred)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, entity.transferId());
            ps.setLong(2, entity.roomId());
            ps.setLong(3, entity.senderId());
            if (entity.receiverId() == null) {
                ps.setNull(4, Types.BIGINT);
            } else {
                ps.setLong(4, entity.receiverId());
            }
            ps.setString(5, entity.fileName());
            ps.setLong(6, entity.fileSize());
            ps.setString(7, entity.sha256Hash());
            ps.setString(8, entity.status());
            ps.setLong(9, entity.bytesTransferred());
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to persist file transfer", ex);
        }
    }

    @Override
    public void updateStatus(String transferId, String status, long bytesTransferred, Long receiverId) {
        String sql = """
                UPDATE file_transfers
                SET status = ?, bytes_transferred = ?, receiver_id = COALESCE(?, receiver_id)
                WHERE transfer_id = ?
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setLong(2, bytesTransferred);
            if (receiverId == null) {
                ps.setNull(3, Types.BIGINT);
            } else {
                ps.setLong(3, receiverId);
            }
            ps.setString(4, transferId);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to update file transfer status", ex);
        }
    }

    @Override
    public Optional<FileTransferEntity> findById(String transferId) {
        String sql = """
                SELECT transfer_id, room_id, sender_id, receiver_id, file_name, file_size,
                       sha256_hash, status, bytes_transferred, updated_at
                FROM file_transfers WHERE transfer_id = ?
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, transferId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                long recv = rs.getLong("receiver_id");
                Long receiverId = rs.wasNull() ? null : recv;
                return Optional.of(new FileTransferEntity(
                        rs.getString("transfer_id"),
                        rs.getLong("room_id"),
                        rs.getLong("sender_id"),
                        receiverId,
                        rs.getString("file_name"),
                        rs.getLong("file_size"),
                        rs.getString("sha256_hash"),
                        rs.getString("status"),
                        rs.getLong("bytes_transferred"),
                        rs.getTimestamp("updated_at") != null
                                ? rs.getTimestamp("updated_at").toInstant()
                                : Instant.now()
                ));
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to find file transfer", ex);
        }
    }
}
