package com.collab.common.validation;

import com.collab.common.exception.ValidationException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strict input and path validation guards at system boundaries.
 */
public final class InputValidator {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_.-]{3,32}$");
    private static final Pattern SAFE_FILENAME_PATTERN = Pattern.compile("^[a-zA-Z0-9][a-zA-Z0-9._ -]{0,179}$");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>\"']+", Pattern.CASE_INSENSITIVE);
    private static final Set<String> WINDOWS_RESERVED = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private InputValidator() {
    }

    public static String validateUsername(String username) {
        if (username == null || !USERNAME_PATTERN.matcher(username).matches()) {
            throw new ValidationException("Username must be 3-32 characters of [a-zA-Z0-9_.-]");
        }
        return username;
    }

    public static String validateDisplayName(String displayName) {
        if (displayName == null) {
            throw new ValidationException("Display name is required");
        }
        String trimmed = displayName.trim();
        if (trimmed.isEmpty() || trimmed.length() > 64 || containsControlChars(trimmed)) {
            throw new ValidationException("Display name must be 1-64 printable characters");
        }
        return trimmed;
    }

    public static String validatePassword(String password) {
        if (password == null || password.length() < 8) {
            throw new ValidationException("Password must be at least 8 characters");
        }
        int utf8Bytes = password.getBytes(StandardCharsets.UTF_8).length;
        if (utf8Bytes > 72) {
            throw new ValidationException("Password exceeds BCrypt 72-byte limit");
        }
        return password;
    }

    public static String validateRoomName(String roomName) {
        if (roomName == null) {
            throw new ValidationException("Room name is required");
        }
        String trimmed = roomName.trim();
        if (trimmed.length() < 2 || trimmed.length() > 64 || containsControlChars(trimmed)) {
            throw new ValidationException("Room name must be 2-64 printable characters");
        }
        return trimmed;
    }

    public static String validateChatContent(String content) {
        if (content == null) {
            throw new ValidationException("Message content is required");
        }
        String trimmed = content.trim();
        if (trimmed.isEmpty() || trimmed.length() > 4000) {
            throw new ValidationException("Message content must be 1-4000 characters");
        }
        return trimmed;
    }

    public static String sanitizeFileName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            throw new ValidationException("File name is required");
        }
        if (rawName.indexOf('\0') >= 0
                || rawName.contains("/")
                || rawName.contains("\\")
                || rawName.contains("..")) {
            throw new ValidationException("Unsafe path characters in file name");
        }
        String trimmed = rawName.trim();
        if (!SAFE_FILENAME_PATTERN.matcher(trimmed).matches()) {
            throw new ValidationException("Invalid file name format");
        }
        int dotIdx = trimmed.indexOf('.');
        String stem = (dotIdx >= 0 ? trimmed.substring(0, dotIdx) : trimmed).toUpperCase();
        if (WINDOWS_RESERVED.contains(stem)) {
            throw new ValidationException("Reserved device filename rejected");
        }
        return trimmed;
    }

    public static Path resolveSafeChildPath(Path baseDir, String rawFileName) {
        if (baseDir == null) {
            throw new ValidationException("Base download directory is required");
        }
        String safeName = sanitizeFileName(rawFileName);
        Path normalizedBase = baseDir.toAbsolutePath().normalize();
        Path resolved = normalizedBase.resolve(safeName).normalize();
        if (!resolved.startsWith(normalizedBase) || resolved.equals(normalizedBase)) {
            throw new ValidationException("Path traversal blocked");
        }
        return resolved;
    }

    public static Optional<String> extractFirstHttpUrl(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = URL_PATTERN.matcher(text);
        if (!matcher.find()) {
            return Optional.empty();
        }
        String candidate = matcher.group().replaceAll("[),.;!?]+$", "");
        return Optional.of(candidate);
    }

    private static boolean containsControlChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isISOControl(c)) {
                return true;
            }
        }
        return false;
    }
}
