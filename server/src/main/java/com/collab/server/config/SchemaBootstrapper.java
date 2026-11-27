package com.collab.server.config;

import com.collab.common.crypto.Sha256Util;
import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

/**
 * Forward-only schema bootstrapper applying {@code db/migration/V001__initial_schema.sql} with SHA-256 verification.
 */
public final class SchemaBootstrapper {

    private static final Logger log = LoggerFactory.getLogger(SchemaBootstrapper.class);
    private static final String MIGRATION_RESOURCE = "db/migration/V001__initial_schema.sql";
    private static final String VERSION = "V001";
    private static final String DESCRIPTION = "initial_schema";

    private final DataSource dataSource;

    public SchemaBootstrapper(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    public void migrate() {
        String sql = loadSql(MIGRATION_RESOURCE);
        String checksum = Sha256Util.sha256Hex(sql);

        try (Connection conn = dataSource.getConnection()) {
            ensureMigrationsTable(conn);
            String recordedChecksum = findRecordedChecksum(conn, VERSION);
            if (recordedChecksum != null) {
                if (!Sha256Util.constantTimeEquals(recordedChecksum, checksum)) {
                    throw new CollabException(ErrorCode.INTERNAL_ERROR,
                            "Migration checksum mismatch for " + VERSION + ": refusing to modify deployed schema");
                }
                log.debug("Schema migration {} already applied and verified", VERSION);
                return;
            }

            for (String stmtSql : splitStatements(sql)) {
                try (Statement stmt = conn.createStatement()) {
                    stmt.execute(stmtSql);
                }
            }
            recordMigration(conn, VERSION, DESCRIPTION, checksum);
            log.info("Applied database migration {} ({})", VERSION, DESCRIPTION);
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Schema migration failed", ex);
        }
    }

    static String[] splitStatements(String sql) {
        StringBuilder cleaned = new StringBuilder();
        for (String line : sql.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("--") && !trimmed.isEmpty()) {
                cleaned.append(line).append('\n');
            }
        }
        return cleaned.toString().split(";\\s*(?:\\R|$)");
    }

    private static void ensureMigrationsTable(Connection conn) throws SQLException {
        String ddl = """
                CREATE TABLE IF NOT EXISTS schema_migrations (
                    version VARCHAR(32) NOT NULL,
                    description VARCHAR(255) NOT NULL,
                    checksum_sha256 CHAR(64) NOT NULL,
                    applied_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
                    PRIMARY KEY (version)
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                """;
        try (Statement stmt = conn.createStatement()) {
            stmt.execute(ddl);
        }
    }

    private static String findRecordedChecksum(Connection conn, String version) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT checksum_sha256 FROM schema_migrations WHERE version = ?")) {
            ps.setString(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static void recordMigration(Connection conn, String version, String desc, String checksum)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO schema_migrations (version, description, checksum_sha256) VALUES (?, ?, ?)")) {
            ps.setString(1, version);
            ps.setString(2, desc);
            ps.setString(3, checksum);
            ps.executeUpdate();
        }
    }

    private static String loadSql(String resource) {
        try (InputStream is = SchemaBootstrapper.class.getClassLoader().getResourceAsStream(resource)) {
            if (is == null) {
                throw new IllegalStateException("Missing migration resource: " + resource);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read migration resource " + resource, ex);
        }
    }
}
