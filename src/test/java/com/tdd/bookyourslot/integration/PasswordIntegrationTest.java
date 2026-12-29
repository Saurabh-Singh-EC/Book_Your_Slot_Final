package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import com.tdd.bookyourslot.integration.support.Mailbox;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordIntegrationTest extends AbstractIntegrationTest {

    private static final String RESET_SUBJECT = "Reset your BookYourSlot password";

    private static final String NEW_PASSWORD = "N3w!password-2030";
    private static final String ALLOWED_CHARACTERS =
            "Password can only contain English letters, digits and special characters, and no spaces.";

    @Autowired private Clock clock;
    @Autowired private PasswordEncoder passwordEncoder;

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
    void theResetLinkIsEmailedToTheUserFromTheConfiguredSender() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);

        String key = requestResetKey(email);

        Mailbox.Email received = mailbox().latestTo(email, RESET_SUBJECT);
        assertThat(received.to()).isEqualTo(email);
        assertThat(received.from()).isEqualTo("BookYourSlot Tests <no-reply@bookyourslot.test>");
        assertThat(received.subject()).isEqualTo(RESET_SUBJECT);
        assertThat(received.text()).contains("http://localhost/api/v1/auth/password-reset/" + key, "within 30 minutes");
    }

    @Test
    void anUnknownEmailGetsTheSameAnswerAndNoEmail() throws Exception {
        String unknown = uniqueEmail();
        String known = uniqueEmail();
        register(known).assertStatus(201);

        postPublic("/auth/password-reset", Map.of("email", unknown)).assertStatus(202);
        postPublic("/auth/password-reset", Map.of("email", known)).assertStatus(202);

        mailbox().latestTo(known, RESET_SUBJECT);
        assertThat(mailbox().find(unknown)).isEmpty();
    }

    @Test
    void theDatabaseKeepsOnlyAHashOfTheResetKey() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String key = requestResetKey(email);

        String stored = jdbcTemplate.queryForObject("select key_hash from reset_password where email = ?", String.class, email);
        assertThat(stored).isNotEqualTo(key).doesNotContain(key)
                .isEqualTo(sha256(key));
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
        registerVerified(email);
        String key = requestResetKey(email);
        // Uses the application's clock, not the database's, so the test works whatever the time zones are.
        jdbcTemplate.update("update reset_password set expires_at = ? where email = ?", LocalDateTime.now(clock).minusMinutes(1), email);

        assertThat(getAs(null, "/auth/password-reset/" + key).assertStatus(400).text()).contains("expired");
        assertThat(postPublic("/auth/password-reset/confirm", reset(key, NEW_PASSWORD, NEW_PASSWORD))
                .assertStatus(400).text()).contains("expired");

        // The password was not changed.
        login(email, PASSWORD).assertStatus(200);
    }

    /** Each request replaces that email's link: that must not lock other users' requests out. */
    @Test
    void differentPeopleAskingForAResetAtTheSameMomentAllGetALink() throws Exception {
        List<String> emails = new ArrayList<>();
        List<Callable<ApiResponse>> requests = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String email = uniqueEmail();
            registerVerified(email);
            emails.add(email);
            requests.add(() -> postPublic("/auth/password-reset", Map.of("email", email)));
        }

        assertThat(runAtTheSameTime(requests)).extracting(ApiResponse::status).containsOnly(202);
        for (String email : emails) {
            mailbox().latestTo(email, RESET_SUBJECT);
        }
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

    @Test
    void newPasswordsAreEnglishLettersDigitsAndSpecialCharactersOnly() throws Exception {
        String withSpace = "Passw0rd! 2030-x";
        Map<String, String> registration = Map.of("firstName", "Al", "lastName", "Ice", "email", uniqueEmail(),
                "password", withSpace, "address", "1 Test Street");
        String token = registerAndLogin(uniqueEmail());

        assertThat(postPublic("/auth/register", registration).assertStatus(400).text()).isEqualTo(ALLOWED_CHARACTERS);
        List<String> refused = List.of(withSpace, "Passw0rd!\u00A02030-x", "Passw0rd!\t2030-x",
                "Pässw0rd!-2030", "Passwörd!-2030", "Passw0rd!-2030ß", "Пароль-2030-xy", "Passw0rd!-2030\uD83D\uDE00");
        for (String password : refused) {
            assertThat(postAs(token, "/users/me/password", change(PASSWORD, password, password)).assertStatus(400).text())
                    .as(password).isEqualTo(ALLOWED_CHARACTERS);
        }
        assertThat(postPublic("/auth/password-reset/confirm", reset("any-key", withSpace, withSpace)).assertStatus(400).text())
                .isEqualTo(ALLOWED_CHARACTERS);
    }

    @Test
    void everyKeyboardSymbolIsAllowed() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);
        String symbols = "Aa1!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~";

        postAs(token, "/users/me/password", change(PASSWORD, symbols, symbols)).assertStatus(204);
        login(email, symbols).assertStatus(200);
    }

    @Test
    void aPasswordFromBeforeTheRuleStillLogsInAndCanBeChanged() throws Exception {
        String email = uniqueEmail();
        String oldPassword = "old pässword with spaces";
        registerVerified(email);
        jdbcTemplate.update("update user_info set password = ? where email = ?", passwordEncoder.encode(oldPassword), email);

        String token = login(email, oldPassword).assertStatus(200).json().at("/access_token").asString();

        postAs(token, "/users/me/password", change(oldPassword, NEW_PASSWORD, NEW_PASSWORD)).assertStatus(204);
        login(email, NEW_PASSWORD).assertStatus(200);
    }

    /** Requests a reset link and takes its key from the email the user receives (the database only has its hash). */
    private String requestResetKey(String email) throws Exception {
        postPublic("/auth/password-reset", Map.of("email", email)).assertStatus(202);
        assertThat(resetLinkCount(email)).isEqualTo(1);
        // Each request replaces the previous link, so wait for the email carrying this one.
        Instant deadline = Instant.now().plusSeconds(10);
        while (true) {
            String key = keyIn(mailbox().latestTo(email, RESET_SUBJECT).text());
            if (sha256(key).equals(storedKeyHash(email)) || Instant.now().isAfter(deadline)) {
                return key;
            }
            Thread.sleep(100);
        }
    }

    private static String keyIn(String emailText) {
        Matcher link = Pattern.compile("/api/v1/auth/password-reset/([A-Za-z0-9_-]+)").matcher(emailText);
        assertThat(link.find()).as("reset link in: " + emailText).isTrue();
        return link.group(1);
    }

    private static String sha256(String key) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
    }

    private String storedKeyHash(String email) {
        return jdbcTemplate.queryForObject("select key_hash from reset_password where email = ?", String.class, email);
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
