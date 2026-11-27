package com.collab.server.repository.jdbc;

import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import com.collab.server.model.LinkPreviewEntity;
import com.collab.server.repository.LinkPreviewRepository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

public final class JdbcLinkPreviewRepository implements LinkPreviewRepository {

    private final DataSource dataSource;

    public JdbcLinkPreviewRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public Optional<LinkPreviewEntity> findFreshByUrlHash(String urlHash, Instant now) {
        String sql = """
                SELECT url_hash, normalized_url, title, description, og_image_url,
                       thumbnail_blob, content_type, fetched_at, expires_at
                FROM link_previews
                WHERE url_hash = ? AND expires_at > ?
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, urlHash);
            ps.setTimestamp(2, Timestamp.from(now));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to query link preview cache", ex);
        }
    }

    @Override
    public void upsert(LinkPreviewEntity entity) {
        String sql = """
                INSERT INTO link_previews
                    (url_hash, normalized_url, title, description, og_image_url, thumbnail_blob, content_type, fetched_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) AS new_row
                ON DUPLICATE KEY UPDATE
                    normalized_url = new_row.normalized_url,
                    title = new_row.title,
                    description = new_row.description,
                    og_image_url = new_row.og_image_url,
                    thumbnail_blob = new_row.thumbnail_blob,
                    content_type = new_row.content_type,
                    fetched_at = new_row.fetched_at,
                    expires_at = new_row.expires_at
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, entity.urlHash());
            ps.setString(2, entity.normalizedUrl());
            ps.setString(3, entity.title());
            ps.setString(4, entity.description());
            ps.setString(5, entity.ogImageUrl());
            ps.setBytes(6, entity.thumbnailBlob().length == 0 ? null : entity.thumbnailBlob());
            ps.setString(7, entity.contentType());
            ps.setTimestamp(8, Timestamp.from(entity.fetchedAt()));
            ps.setTimestamp(9, Timestamp.from(entity.expiresAt()));
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to cache link preview", ex);
        }
    }

    private static LinkPreviewEntity mapRow(ResultSet rs) throws SQLException {
        return new LinkPreviewEntity(
                rs.getString("url_hash"),
                rs.getString("normalized_url"),
                rs.getString("title"),
                rs.getString("description"),
                rs.getString("og_image_url"),
                rs.getBytes("thumbnail_blob"),
                rs.getString("content_type"),
                rs.getTimestamp("fetched_at").toInstant(),
                rs.getTimestamp("expires_at").toInstant()
        );
    }
}
