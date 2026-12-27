package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Refused requests are logged by which field failed and why, never with the values sent: they can be passwords. */
@ExtendWith(OutputCaptureExtension.class)
class SecretsInLogsIntegrationTest extends AbstractIntegrationTest {

    private static final String SECRET = "MySecret-pw";   // 11 characters: refused as too short

    @Test
    void aRefusedPasswordIsNotLogged(CapturedOutput output) throws Exception {
        String token = registerAndLogin(uniqueEmail());

        postPublic("/auth/register", Map.of("firstName", "A", "lastName", "B", "email", uniqueEmail(),
                "password", SECRET, "address", "1 Test Street")).assertStatus(400);
        postAs(token, "/users/me/password", Map.of("oldPassword", PASSWORD, "newPassword", SECRET,
                "confirmNewPassword", SECRET)).assertStatus(400);
        postPublic("/auth/password-reset/confirm", Map.of("key", "any-key", "newPassword", SECRET,
                "confirmNewPassword", SECRET)).assertStatus(400);

        assertThat(output).doesNotContain(SECRET)
                .contains("Invalid request: [password: Password must be between 12 and 72 characters long.]");
    }

    @Test
    void aBrokenBodyIsNotQuotedInTheLog(CapturedOutput output) throws Exception {
        // Quotes forgotten around the password: the JSON parser's own message would quote it.
        call(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"a@b.ch\", \"password\": " + SECRET + "}")).assertStatus(400);

        assertThat(output).doesNotContain(SECRET).contains("Request failed with 400: unreadable body");
    }
}
