package com.tdd.bookyourslot.dto.user;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Requests holding passwords, keys or tokens never print them, should one ever be logged. */
class SecretsInToStringTest {

    private static final String SECRET = "the-secret-value";

    @Test
    void secretsAreLeftOut() {
        assertThat(new RegisterRequestDTO("Ada", "Lovelace", "ada@example.com", SECRET, "1 Street").toString())
                .doesNotContain(SECRET).contains("ada@example.com");
        assertThat(new LoginRequestDTO("ada@example.com", SECRET).toString()).doesNotContain(SECRET).contains("ada@example.com");
        assertThat(new ChangePasswordRequestDTO(SECRET, SECRET, SECRET).toString()).doesNotContain(SECRET);
        assertThat(new DeleteAccountRequestDTO(SECRET).toString()).doesNotContain(SECRET);
        assertThat(new PasswordResetConfirmRequestDTO(SECRET, SECRET, SECRET).toString()).doesNotContain(SECRET);
        assertThat(new RefreshTokenRequestDTO(SECRET).toString()).doesNotContain(SECRET);
        assertThat(new EmailVerificationConfirmRequestDTO(SECRET).toString()).doesNotContain(SECRET);
    }
}
