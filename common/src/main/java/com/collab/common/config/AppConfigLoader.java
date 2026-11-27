package com.collab.common.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Loads configuration with precedence: System Environment > .env file > classpath/default Properties.
 */
public final class AppConfigLoader {

    private static final Logger log = LoggerFactory.getLogger(AppConfigLoader.class);

    private AppConfigLoader() {
    }

    public static AppConfig loadDefault(String classpathResource) {
        Properties props = new Properties();
        if (classpathResource != null && !classpathResource.isBlank()) {
            try (InputStream is = AppConfigLoader.class.getClassLoader().getResourceAsStream(classpathResource)) {
                if (is != null) {
                    props.load(is);
                }
            } catch (IOException ex) {
                log.warn("Failed to read classpath resource {}", classpathResource, ex);
            }
        }
        Path envPath = locateEnvFile();
        return loadFrom(envPath, System.getenv(), props);
    }

    public static AppConfig loadFrom(Path envFile, Map<String, String> envOverrides, Properties defaults) {
        Map<String, String> merged = new LinkedHashMap<>();
        if (defaults != null) {
            for (String name : defaults.stringPropertyNames()) {
                merged.put(name, defaults.getProperty(name));
            }
        }
        if (envFile != null && Files.isRegularFile(envFile)) {
            parseDotEnv(envFile, merged);
        }
        if (envOverrides != null) {
            for (Map.Entry<String, String> entry : envOverrides.entrySet()) {
                if (entry.getValue() != null) {
                    merged.put(entry.getKey(), entry.getValue());
                }
            }
        }
        return new AppConfig(merged);
    }

    private static Path locateEnvFile() {
        String explicit = System.getenv("COLLAB_ENV_FILE");
        if (explicit != null && !explicit.isBlank()) {
            Path p = Path.of(explicit.trim());
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        for (Path candidate : List.of(Path.of(".env"), Path.of("..", ".env"))) {
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static void parseDotEnv(Path envFile, Map<String, String> target) {
        try {
            List<String> lines = Files.readAllLines(envFile, StandardCharsets.UTF_8);
            for (String rawLine : lines) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int eqIdx = line.indexOf('=');
                if (eqIdx <= 0) {
                    continue;
                }
                String key = line.substring(0, eqIdx).trim();
                String val = stripOptionalQuotes(line.substring(eqIdx + 1).trim());
                target.put(key, val);
            }
        } catch (IOException ex) {
            log.warn("Could not read .env file at {}", envFile, ex);
        }
    }

    private static String stripOptionalQuotes(String val) {
        if (val.length() >= 2
                && ((val.startsWith("\"") && val.endsWith("\""))
                || (val.startsWith("'") && val.endsWith("'")))) {
            return val.substring(1, val.length() - 1);
        }
        return val;
    }
}
