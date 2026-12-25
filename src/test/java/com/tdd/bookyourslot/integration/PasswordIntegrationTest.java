package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import com.tdd.bookyourslot.service.ResetPasswordService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.LocalDateTime;

import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

class PasswordIntegrationTest extends AbstractIntegrationTest {

    private static final String NEW_PASSWORD = "N3w!password-2030";

    @MockitoSpyBean private ResetPasswordService resetPasswordService;

    @Autowired private Clock clock;

    @Test
    void loggedInUserCanChangePassword() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);

        assertThat(postAs(token, "/users/me/password", change("Wrong-old-password1", NEW_PASSWORD, NEW_PASSWORD))
                .assertStatus(400).text()).contains("old password is incorrect");
        assertThat(postAs(token, "/users/me/password", change(PASSWORD, NEW_PASSWORD, "Different-password1"))
                .assertStatus(400).text()).contains("do not match");

        postAs(token, "/users/me/password", change(PASSWORD, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(204);

        login(email, NEW_PASSWORD).assertStatus(200);
        login(email, PASSWORD).assertStatus(400);
    }

    @Test
    void forgotPasswordForUnknownEmailLooksTheSameAndStoresNothing() throws Exception {
        String unknown = uniqueEmail();

        postPublic("/auth/password-reset", Map.of("email", unknown)).assertStatus(202);

        assertThat(resetLinkCount(unknown)).isZero();
    }

    @Test
    void resetLinkFlow() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);

        String key = requestResetKey(email);
        getAs(null, "/auth/password-reset/" + key).assertStatus(204);

        // Wrong confirmation is refused and the link stays usable.
        assertThat(postPublic("/auth/password-reset/confirm", reset(key, NEW_PASSWORD, "Different-password1"))
                .assertStatus(400).text()).contains("do not match");

        postPublic("/auth/password-reset/confirm", reset(key, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(204);
        login(email, NEW_PASSWORD).assertStatus(200);
        login(email, PASSWORD).assertStatus(400);

        // A used link cannot be used again.
        postPublic("/auth/password-reset/confirm", reset(key, "Another-password1", "Another-password1")).assertStatus(400);
    }

    @Test
    void theDatabaseKeepsOnlyAHashOfTheResetKey() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String key = requestResetKey(email);

        String stored = jdbcTemplate.queryForObject("select key_hash from reset_password where email = ?", String.class, email);
        assertThat(stored).isNotEqualTo(key).doesNotContain(key)
                .isEqualTo(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void checkingAResetLinkRevealsNothingAboutTheAccount() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String key = requestResetKey(email);

        assertThat(getAs(null, "/auth/password-reset/" + key).assertStatus(204).json()).isNull();
    }

    @Test
    void passwordsMustBeAtLeast12Characters() throws Exception {
        String shortPassword = "Short-pw-11";
        String tooLong = "x".repeat(73);
        Map<String, String> registration = Map.of("firstName", "Al", "lastName", "Ice", "email", uniqueEmail(),
                "password", shortPassword, "address", "1 Test Street");

        assertThat(postPublic("/auth/register", registration).assertStatus(400).text())
                .isEqualTo("Password must be between 12 and 72 characters long.");
        String token = registerAndLogin(uniqueEmail());
        assertThat(postAs(token, "/users/me/password", change(PASSWORD, tooLong, tooLong)).assertStatus(400).text())
                .isEqualTo("Password must be between 12 and 72 characters long.");
        assertThat(postPublic("/auth/password-reset/confirm", reset("any-key", shortPassword, shortPassword)).assertStatus(400).text())
                .isEqualTo("Password must be between 12 and 72 characters long.");
    }

    @Test
    void expiredResetLinkCannotBeVerifiedOrUsed() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String key = requestResetKey(email);
        // Uses the application's clock, not the database's, so the test works whatever the time zones are.
        jdbcTemplate.update("update reset_password set expires_at = ? where email = ?", LocalDateTime.now(clock).minusMinutes(1), email);

        assertThat(getAs(null, "/auth/password-reset/" + key).assertStatus(400).text()).contains("expired");
        assertThat(postPublic("/auth/password-reset/confirm", reset(key, NEW_PASSWORD, NEW_PASSWORD))
                .assertStatus(400).text()).contains("expired");

        // The password was not changed.
        login(email, PASSWORD).assertStatus(200);
    }

    @Test
    void newRequestReplacesThePreviousLink() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);

        String firstKey = requestResetKey(email);
        String secondKey = requestResetKey(email);

        assertThat(resetLinkCount(email)).isEqualTo(1);
        postPublic("/auth/password-reset/confirm", reset(firstKey, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(400);
        postPublic("/auth/password-reset/confirm", reset(secondKey, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(204);
    }

    @Test
    void changingThePasswordSignsOutEveryExistingSession() throws Exception {
        String email = uniqueEmail();
        String laptop = registerAndLogin(email);
        String phone = login(email, PASSWORD).json().at("/access_token").asString();
        String someoneElse = registerAndLogin(uniqueEmail());

        postAs(laptop, "/users/me/password", change(PASSWORD, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(204);

        for (String oldToken : List.of(laptop, phone)) {
            assertThat(getAs(oldToken, "/users/me").assertStatus(401).text())
                    .isEqualTo("Your password was changed. Please log in again.");
        }
        String fresh = login(email, NEW_PASSWORD).assertStatus(200).json().at("/access_token").asString();
        getAs(fresh, "/users/me").assertStatus(200);
        getAs(someoneElse, "/users/me").assertStatus(200);
    }

    @Test
    void resettingAForgottenPasswordSignsOutEveryExistingSession() throws Exception {
        String email = uniqueEmail();
        String oldToken = registerAndLogin(email);
        String key = requestResetKey(email);

        postPublic("/auth/password-reset/confirm", reset(key, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(204);

        getAs(oldToken, "/users/me").assertStatus(401);
        String fresh = login(email, NEW_PASSWORD).json().at("/access_token").asString();
        getAs(fresh, "/users/me").assertStatus(200);
    }

    @Test
    void missingPasswordFieldsAreA400NotAServerError() throws Exception {
        String token = registerAndLogin(uniqueEmail());

        assertThat(postPublic("/auth/password-reset/confirm", Map.of()).assertStatus(400).text())
                .contains("Reset key is required", "New password cannot be empty", "Confirm password cannot be empty");
        assertThat(postAs(token, "/users/me/password", Map.of("newPassword", NEW_PASSWORD)).assertStatus(400).text())
                .contains("Old password cannot be empty", "Confirm password cannot be empty");
        // A failed attempt changes nothing: the token still works.
        getAs(token, "/users/me").assertStatus(200);
    }

    /** Requests a reset link and takes its key from the link the app creates (the database only has its hash). */
    private String requestResetKey(String email) throws Exception {
        AtomicReference<String> link = new AtomicReference<>();
        doAnswer(call -> {
            link.set((String) call.callRealMethod());
            return link.get();
        }).when(resetPasswordService).createResetLink(email);
        postPublic("/auth/password-reset", Map.of("email", email)).assertStatus(202);
        assertThat(resetLinkCount(email)).isEqualTo(1);
        return link.get().substring(link.get().lastIndexOf('/') + 1);
    }

    private int resetLinkCount(String email) {
        return jdbcTemplate.queryForObject("select count(*) from reset_password where email = ?", Integer.class, email);
    }

    private static Map<String, String> change(String oldPassword, String newPassword, String confirm) {
        return Map.of("oldPassword", oldPassword, "newPassword", newPassword, "confirmNewPassword", confirm);
    }

    private static Map<String, String> reset(String key, String newPassword, String confirm) {
        return Map.of("key", key, "newPassword", newPassword, "confirmNewPassword", confirm);
    }
}
