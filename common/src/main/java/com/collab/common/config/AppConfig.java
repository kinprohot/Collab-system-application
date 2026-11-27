package com.collab.common.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable configuration container backed by merged properties and environment variables.
 */
public final class AppConfig {

    private final Map<String, String> values;

    public AppConfig(Map<String, String> values) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    public String getString(String key, String defaultValue) {
        String val = values.get(key);
        return (val == null || val.isBlank()) ? defaultValue : val.trim();
    }

    public String getRequired(String key) {
        String val = values.get(key);
        if (val == null || val.isBlank()) {
            throw new IllegalStateException("Missing required configuration key: " + key);
        }
        return val.trim();
    }

    public int getInt(String key, int defaultValue) {
        String val = values.get(key);
        if (val == null || val.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(val.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("Invalid integer config for key " + key, ex);
        }
    }

    public long getLong(String key, long defaultValue) {
        String val = values.get(key);
        if (val == null || val.isBlank()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalStateException("Invalid long config for key " + key, ex);
        }
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String val = values.get(key);
        if (val == null || val.isBlank()) {
            return defaultValue;
        }
        return Boolean.parseBoolean(val.trim());
    }
}
