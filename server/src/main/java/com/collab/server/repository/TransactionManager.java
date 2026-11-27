package com.collab.server.repository;

import com.collab.common.exception.CollabException;
import com.collab.common.exception.ErrorCode;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

/**
 * Coordinates short, explicit JDBC transactions with deterministic rollback on failure.
 */
public final class TransactionManager {

    private final DataSource dataSource;

    public TransactionManager(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    public <T> T inTransaction(SqlWork<T> work) {
        try (Connection conn = dataSource.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                T result = work.execute(conn);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException ex) {
                try {
                    conn.rollback();
                } catch (SQLException suppressed) {
                    ex.addSuppressed(suppressed);
                }
                if (ex instanceof CollabException ce) {
                    throw ce;
                }
                throw new CollabException(ErrorCode.INTERNAL_ERROR, "Database transaction failed", ex);
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException ignored) {
                }
            }
        } catch (SQLException ex) {
            throw new CollabException(ErrorCode.INTERNAL_ERROR, "Failed to acquire database connection", ex);
        }
    }
}
