package com.codeWithSrb.bookyourslot.integration;

import com.codeWithSrb.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.LocalDateTime;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Changing a password while logged in, and the forgot-password link flow. */
class PasswordIntegrationTest extends AbstractIntegrationTest {

    private static final String NEW_PASSWORD = "N3w!password";

    @Autowired private Clock clock;

    @Test
    void loggedInUserCanChangePassword() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);

        assertThat(postAs(token, "/user/reset-password", change("WrongOld1!", NEW_PASSWORD, NEW_PASSWORD))
                .assertStatus(400).text()).contains("old password is incorrect");
        assertThat(postAs(token, "/user/reset-password", change(PASSWORD, NEW_PASSWORD, "Different1!"))
                .assertStatus(400).text()).contains("do not match");

        postAs(token, "/user/reset-password", change(PASSWORD, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(200);

        login(email, NEW_PASSWORD).assertStatus(200);
        login(email, PASSWORD).assertStatus(400);
    }

    @Test
    void forgotPasswordForUnknownEmailLooksTheSameAndStoresNothing() throws Exception {
        String unknown = uniqueEmail();

        postPublic("/reset-password", Map.of("email", unknown)).assertStatus(200);

        assertThat(resetUrlsFor(unknown)).isEmpty();
    }

    @Test
    void resetLinkFlow() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(200);

        String key = requestResetKey(email);
        getAs(null, "/verify/password/" + key).assertStatus(200);

        // Wrong confirmation is refused and the link stays usable.
        assertThat(postPublic("/reset-password/key", reset(key, NEW_PASSWORD, "Different1!"))
                .assertStatus(400).text()).contains("do not match");

        postPublic("/reset-password/key", reset(key, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(200);
        login(email, NEW_PASSWORD).assertStatus(200);
        login(email, PASSWORD).assertStatus(400);

        // A used link cannot be used again.
        postPublic("/reset-password/key", reset(key, "Another1!", "Another1!")).assertStatus(400);
    }

    @Test
    void expiredResetLinkCannotBeVerifiedOrUsed() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(200);
        String key = requestResetKey(email);
        // Uses the application's clock, not the database's, so the test works whatever the time zones are.
        jdbcTemplate.update("update reset_password set date = ? where email = ?", LocalDateTime.now(clock).minusMinutes(1), email);

        assertThat(getAs(null, "/verify/password/" + key).assertStatus(400).text()).contains("expired");
        assertThat(postPublic("/reset-password/key", reset(key, NEW_PASSWORD, NEW_PASSWORD))
                .assertStatus(400).text()).contains("expired");

        // The password was not changed.
        login(email, PASSWORD).assertStatus(200);
    }

    @Test
    void newRequestReplacesThePreviousLink() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(200);

        String firstKey = requestResetKey(email);
        String secondKey = requestResetKey(email);

        assertThat(resetUrlsFor(email)).hasSize(1);
        postPublic("/reset-password/key", reset(firstKey, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(400);
        postPublic("/reset-password/key", reset(secondKey, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(200);
    }

    /** Requests a reset link and reads its key from the database (no email is sent yet). */
    private String requestResetKey(String email) throws Exception {
        postPublic("/reset-password", Map.of("email", email)).assertStatus(200);
        List<String> urls = resetUrlsFor(email);
        assertThat(urls).hasSize(1);
        String url = urls.get(0);
        return url.substring(url.lastIndexOf('/') + 1);
    }

    private List<String> resetUrlsFor(String email) {
        return jdbcTemplate.queryForList("select reset_url from reset_password where email = ?", String.class, email);
    }

    private static Map<String, String> change(String oldPassword, String newPassword, String confirm) {
        return Map.of("oldPassword", oldPassword, "newPassword", newPassword, "confirmNewPassword", confirm);
    }

    private static Map<String, String> reset(String key, String newPassword, String confirm) {
        return Map.of("key", key, "newPassword", newPassword, "confirmNewPassword", confirm);
    }
}
