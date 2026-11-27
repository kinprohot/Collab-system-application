package com.collab.server.repository.jdbc;

import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.common.protocol.udp.RoomMulticastMapper;
import com.collab.server.model.RoomEntity;
import com.collab.server.repository.RoomRepository;
import com.collab.server.repository.TransactionManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

public final class JdbcRoomRepository implements RoomRepository {

    private final DataSource dataSource;
    private final TransactionManager txManager;

    public JdbcRoomRepository(DataSource dataSource, TransactionManager txManager) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.txManager = Objects.requireNonNull(txManager, "txManager");
    }

    @Override
    public RoomEntity create(String name, String description, long createdBy) {
        return txManager.inTransaction(conn -> {
            ThreadLocalRandom rng = ThreadLocalRandom.current();
            int oct3 = rng.nextInt(1, 251);
            int oct4 = rng.nextInt(1, 251);
            int tempPort = rng.nextInt(15_000, 55_000);
            String insertSql = "INSERT INTO rooms (name, description, multicast_ip, multicast_port, created_by) "
                    + "VALUES (?, ?, ?, ?, ?)";
            long roomId;
            try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, name);
                ps.setString(2, description == null ? "" : description);
                ps.setString(3, "230.254." + oct3 + "." + oct4);
                ps.setInt(4, tempPort);
                ps.setLong(5, createdBy);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (!keys.next()) {
                        throw new CollabException(ErrorCode.INTERNAL_ERROR, "Missing generated room ID");
                    }
                    roomId = keys.getLong(1);
                }
            } catch (SQLException ex) {
                if ("23000".equals(ex.getSQLState())) {
                    String msg = ex.getMessage() != null && ex.getMessage().contains("uq_rooms_multicast")
                            ? "Concurrent multicast assignment conflict; please retry"
                            : "Room name already exists";
                    throw new CollabException(ErrorCode.CONFLICT, msg);
                }
                throw ex;
            }

            String mcastIp = RoomMulticastMapper.multicastIpForRoom(roomId);
            int mcastPort = RoomMulticastMapper.multicastPortForRoom(roomId);
            try (PreparedStatement upd = conn.prepareStatement(
                    "UPDATE rooms SET multicast_ip = ?, multicast_port = ? WHERE id = ?")) {
                upd.setString(1, mcastIp);
                upd.setInt(2, mcastPort);
                upd.setLong(3, roomId);
                upd.executeUpdate();
            }
            return new RoomEntity(roomId, name, description == null ? "" : description,
                    mcastIp, mcastPort, createdBy, Instant.now());
        });
    }

    @Override
    public Optional<RoomEntity> findById(long roomId) {
        String sql = "SELECT id, name, description, multicast_ip, multicast_port, created_by, created_at "
                + "FROM rooms WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, roomId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to find room", ex);
        }
    }

    @Override
    public Optional<RoomEntity> findByName(String name) {
        String sql = "SELECT id, name, description, multicast_ip, multicast_port, created_by, created_at "
                + "FROM rooms WHERE name = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to find room by name", ex);
        }
    }

    @Override
    public List<RoomEntity> findAll() {
        String sql = "SELECT id, name, description, multicast_ip, multicast_port, created_by, created_at "
                + "FROM rooms ORDER BY id ASC LIMIT 200";
        List<RoomEntity> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(mapRow(rs));
            }
            return result;
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to list rooms", ex);
        }
    }

    @Override
    public void addMember(long roomId, long userId) {
        String sql = "INSERT IGNORE INTO room_members (room_id, user_id) VALUES (?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, roomId);
            ps.setLong(2, userId);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to add room member", ex);
        }
    }

    @Override
    public void removeMember(long roomId, long userId) {
        String sql = "DELETE FROM room_members WHERE room_id = ? AND user_id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, roomId);
            ps.setLong(2, userId);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to remove room member", ex);
        }
    }

    @Override
    public boolean isMember(long roomId, long userId) {
        String sql = "SELECT 1 FROM room_members WHERE room_id = ? AND user_id = ? LIMIT 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, roomId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to check room membership", ex);
        }
    }

    private static RoomEntity mapRow(ResultSet rs) throws SQLException {
        Timestamp ts = rs.getTimestamp("created_at");
        return new RoomEntity(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("description"),
                rs.getString("multicast_ip"),
                rs.getInt("multicast_port"),
                rs.getLong("created_by"),
                ts != null ? ts.toInstant() : Instant.now()
        );
    }
}
