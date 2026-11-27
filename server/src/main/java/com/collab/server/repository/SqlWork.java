package com.collab.server.repository;

import java.sql.Connection;
import java.sql.SQLException;

@FunctionalInterface
public interface SqlWork<T> {
    T execute(Connection conn) throws SQLException;
}
