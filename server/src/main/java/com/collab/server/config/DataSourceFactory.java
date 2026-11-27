package com.collab.server.config;

import com.collab.common.config.AppConfig;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

/**
 * Configures HikariCP pool tuned for MySQL 8.0 (pool recycling below wait_timeout, UTC sessions).
 */
public final class DataSourceFactory {

    private DataSourceFactory() {
    }

    public static HikariDataSource create(AppConfig config) {
        String url = config.getRequired("DB_URL");
        String user = config.getRequired("DB_USER");
        String password = config.getRequired("DB_PASSWORD");
        int maxPool = config.getInt("DB_POOL_MAX", 10);

        HikariConfig hc = new HikariConfig();
        hc.setPoolName("CollabMySqlPool");
        hc.setJdbcUrl(url);
        hc.setUsername(user);
        hc.setPassword(password);
        hc.setMaximumPoolSize(maxPool);
        hc.setMinimumIdle(Math.min(2, maxPool));
        hc.setConnectionTimeout(5_000L);
        hc.setMaxLifetime(240_000L);     // below MySQL wait_timeout=300s
        hc.setKeepaliveTime(60_000L);
        hc.setLeakDetectionThreshold(10_000L);
        hc.setConnectionInitSql("SET time_zone = '+00:00'");
        hc.addDataSourceProperty("cachePrepStmts", "true");
        hc.addDataSourceProperty("prepStmtCacheSize", "250");
        hc.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        return new HikariDataSource(hc);
    }
}
