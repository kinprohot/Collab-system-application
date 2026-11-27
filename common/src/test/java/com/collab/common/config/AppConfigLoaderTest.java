package com.collab.common.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AppConfigLoaderTest {

    @Test
    void loadFrom_appliesPrecedenceEnvOverDotEnvOverProperties(@TempDir Path tempDir) throws Exception {
        Path envFile = tempDir.resolve(".env");
        Files.writeString(envFile, """
                # comment
                SERVER_HOST=192.168.1.50
                SERVER_TCP_PORT=9100
                DB_PASSWORD="quoted#value"
                """);

        Properties defaults = new Properties();
        defaults.setProperty("SERVER_HOST", "127.0.0.1");
        defaults.setProperty("SERVER_TCP_PORT", "9000");
        defaults.setProperty("MULTICAST_TTL", "1");

        AppConfig cfg = AppConfigLoader.loadFrom(
                envFile,
                Map.of("SERVER_TCP_PORT", "9200"),
                defaults
        );

        assertThat(cfg.getString("SERVER_HOST", "")).isEqualTo("192.168.1.50");
        assertThat(cfg.getInt("SERVER_TCP_PORT", 0)).isEqualTo(9200);
        assertThat(cfg.getString("DB_PASSWORD", "")).isEqualTo("quoted#value");
        assertThat(cfg.getInt("MULTICAST_TTL", 0)).isEqualTo(1);
        assertThatThrownBy(() -> cfg.getRequired("MISSING_SECRET"))
                .isInstanceOf(IllegalStateException.class);
    }
}
