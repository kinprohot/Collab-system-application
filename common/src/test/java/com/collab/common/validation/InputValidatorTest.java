package com.collab.common.validation;

import com.collab.common.exception.ValidationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InputValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {"alice", "bob_99", "user.name-1"})
    void validateUsername_valid_succeeds(String username) {
        assertThat(InputValidator.validateUsername(username)).isEqualTo(username);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ab", "bad user", "admin/root", "waytoolongusername_1234567890123456"})
    void validateUsername_invalid_throwsValidationException(String username) {
        assertThatThrownBy(() -> InputValidator.validateUsername(username))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void validatePassword_enforcesMin8AndMax72Utf8BytesForBCrypt() {
        assertThatThrownBy(() -> InputValidator.validatePassword("short"))
                .isInstanceOf(ValidationException.class);
        String over72 = "a".repeat(73);
        assertThatThrownBy(() -> InputValidator.validatePassword(over72))
                .isInstanceOf(ValidationException.class);
        String multiByteOver72 = "ă".repeat(37); // 74 UTF-8 bytes
        assertThatThrownBy(() -> InputValidator.validatePassword(multiByteOver72))
                .isInstanceOf(ValidationException.class);
        assertThat(InputValidator.validatePassword("StrongPass123!")).isEqualTo("StrongPass123!");
    }

    @ParameterizedTest
    @ValueSource(strings = {"../secret.txt", "..\\evil.exe", "dir/file.txt", "CON", "NUL.txt", ".hidden", "bad\u0000name.txt"})
    void sanitizeFileName_rejectsTraversalAndReservedNames(String fileName) {
        assertThatThrownBy(() -> InputValidator.sanitizeFileName(fileName))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void resolveSafeChildPath_blocksEscapeOutsideBaseDir(@TempDir Path tempDir) {
        Path safe = InputValidator.resolveSafeChildPath(tempDir, "lecture-notes_v1.pdf");
        assertThat(safe.getParent()).isEqualTo(tempDir.toAbsolutePath().normalize());
        assertThat(safe.getFileName().toString()).isEqualTo("lecture-notes_v1.pdf");

        assertThatThrownBy(() -> InputValidator.resolveSafeChildPath(tempDir, "../../etc/passwd"))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void extractFirstHttpUrl_findsHttpOrHttpsAndIgnoresOthers() {
        assertThat(InputValidator.extractFirstHttpUrl("Check https://example.com/docs?q=1 now"))
                .contains("https://example.com/docs?q=1");
        assertThat(InputValidator.extractFirstHttpUrl("No links here ftp://files.local/a"))
                .isEmpty();
    }
}
