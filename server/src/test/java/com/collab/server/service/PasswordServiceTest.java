package com.collab.server.service;

import com.collab.common.exception.AuthException;
import com.collab.common.exception.ValidationException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordServiceTest {

    private final PasswordService service = new PasswordService(4); // fast work factor in unit tests

    @Test
    void hashAndVerify_succeedsForValidPassword() {
        String hash = service.hash("DemoPass123!");
        assertThat(hash).startsWith("$2a$04$");
        assertThat(service.matches("DemoPass123!", hash)).isTrue();
        assertThat(service.matches("WrongPass123!", hash)).isFalse();
    }

    @Test
    void hash_rejectsShortOrOver72BytePassword() {
        assertThatThrownBy(() -> service.hash("1234567"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.hash("x".repeat(73)))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void verifyOrThrow_throwsAuthExceptionOnMismatch() {
        String hash = service.hash("DemoPass123!");
        assertThatThrownBy(() -> service.verifyOrThrow("Nope12345!", hash))
                .isInstanceOf(AuthException.class);
    }
}
