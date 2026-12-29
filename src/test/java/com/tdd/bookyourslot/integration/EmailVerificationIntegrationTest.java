package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import com.tdd.bookyourslot.integration.support.Mailbox;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Registering sends a link that proves the email address belongs to the person who registered; until it is followed,
 * the account cannot log in.
 */
class EmailVerificationIntegrationTest extends AbstractIntegrationTest {

    private static final String SUBJECT = "Confirm your email address for BookYourSlot";
    private static final String INVALID = "This verification link is invalid or has expired. Please request a new one.";
    private static final String NOT_VERIFIED =
            "Please confirm your email address first, using the link we sent you. You can ask for a new link.";
    private static final Pattern KEY = Pattern.compile("verify-email\\?key=([A-Za-z0-9_-]+)");

    @Autowired private Clock clock;

    @Test
    void registeringEmailsALinkThatVerifiesTheAccountOnceAndOnlyThenItCanLogIn() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        assertThat(isVerified(email)).isFalse();
        ApiResponse refused = login(email, PASSWORD).assertStatus(403);
        assertThat(refused.text()).isEqualTo(NOT_VERIFIED);
        assertThat(refused.json().at("/access_token").isMissingNode()).isTrue();

        Mailbox.Email received = mailbox().latestTo(email, SUBJECT);
        assertThat(received.from()).isEqualTo("BookYourSlot Tests <no-reply@bookyourslot.test>");
        assertThat(received.text()).contains("http://localhost/verify-email?key=", "within 24 hours");
        String key = keyIn(received);

        confirm(key).assertStatus(204);
        assertThat(isVerified(email)).isTrue();
        assertThat(links(email)).isZero();
        login(email, PASSWORD).assertStatus(200);

        assertThat(confirm(key).assertStatus(400).json().at("/detail").asString()).isEqualTo(INVALID);
    }

    @Test
    void aWrongPasswordDoesNotRevealThatTheAccountIsUnverified() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);

        ApiResponse wrongPassword = login(email, "WrongPassw0rd!").assertStatus(400);
        ApiResponse unknownEmail = login(uniqueEmail(), PASSWORD).assertStatus(400);

        assertThat(wrongPassword.json()).isEqualTo(unknownEmail.json());
    }

    @Test
    void anExpiredOrUnknownLinkIsRefused() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String key = keyIn(mailbox().latestTo(email, SUBJECT));
        // Uses the application's clock, not the database's, so the test works whatever the time zones are.
        jdbcTemplate.update("update email_verification set expires_at = ? "
                + "where fk_user_id = (select id from user_info where email = ?)", LocalDateTime.now(clock).minusMinutes(1), email);

        assertThat(confirm(key).assertStatus(400).json().at("/detail").asString()).isEqualTo(INVALID);
        assertThat(confirm("no-such-key").assertStatus(400).json().at("/detail").asString()).isEqualTo(INVALID);
        assertThat(isVerified(email)).isFalse();
    }

    @Test
    void aNewLinkReplacesTheOldOne() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String first = keyIn(mailbox().latestTo(email, SUBJECT));
        allowResend(email);

        resend(email).assertStatus(202);
        String second = newKeyAfter(email, first);

        confirm(first).assertStatus(400);
        confirm(second).assertStatus(204);
        assertThat(isVerified(email)).isTrue();
    }

    @Test
    void aResendWithinTwoMinutesSendsNothingNew() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String key = keyIn(mailbox().latestTo(email, SUBJECT));
        String stored = storedHash(email);

        resend(email).assertStatus(202);

        assertThat(storedHash(email)).isEqualTo(stored);
        assertThat(mailbox().count(email, SUBJECT)).isEqualTo(1);
        confirm(key).assertStatus(204);
    }

    /** The resend limit holds also for requests arriving at the same moment (a script, a double-click). */
    @Test
    void resendsArrivingTogetherSendOneEmail() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String first = keyIn(mailbox().latestTo(email, SUBJECT));
        allowResend(email);
        List<Callable<ApiResponse>> requests = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            requests.add(() -> resend(email));
        }

        assertThat(runAtTheSameTime(requests)).extracting(ApiResponse::status).containsOnly(202);

        newKeyAfter(email, first);
        Thread.sleep(1000); // any further email would be sent by now: they go out right after each commit
        assertThat(mailbox().count(email, SUBJECT)).isEqualTo(2);
        assertThat(links(email)).isOne();
    }

    @Test
    void anUnverifiedAccountWithoutALinkGetsOneOnResend() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String first = keyIn(mailbox().latestTo(email, SUBJECT));
        // As for an account registered on the version before email verification, during an update.
        jdbcTemplate.update("delete from email_verification where fk_user_id = (select id from user_info where email = ?)", email);

        resend(email).assertStatus(202);

        confirm(newKeyAfter(email, first)).assertStatus(204);
        assertThat(isVerified(email)).isTrue();
    }

    @Test
    void aResendAnswersTheSameForUnknownAndVerifiedAccounts() throws Exception {
        String unknown = uniqueEmail();
        String verified = uniqueEmail();
        register(verified).assertStatus(201);
        confirm(keyIn(mailbox().latestTo(verified, SUBJECT))).assertStatus(204);
        allowResend(verified);

        resend(unknown).assertStatus(202);
        resend(verified).assertStatus(202);

        assertThat(links(verified)).isZero();
        assertThat(mailbox().find(unknown)).isEmpty();
    }

    @Test
    void aCompletedPasswordResetAlsoVerifiesTheEmail() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        postPublic("/auth/password-reset", Map.of("email", email)).assertStatus(202);
        Matcher reset = Pattern.compile("password-reset/([A-Za-z0-9_-]+)")
                .matcher(mailbox().latestTo(email, "Reset your BookYourSlot password").text());
        assertThat(reset.find()).isTrue();

        postPublic("/auth/password-reset/confirm", Map.of("key", reset.group(1),
                "newPassword", "N3w!password-2030", "confirmNewPassword", "N3w!password-2030")).assertStatus(204);

        assertThat(isVerified(email)).isTrue();
        assertThat(links(email)).isZero();
        login(email, "N3w!password-2030").assertStatus(200);
    }

    @Test
    void missingFieldsAreA400() throws Exception {
        assertThat(confirm(null).assertStatus(400).text()).contains("Verification key is required");
        assertThat(postPublic("/auth/email-verification/resend", Map.of("email", "not-an-email")).assertStatus(400).text())
                .contains("Invalid email");
    }

    private ApiResponse confirm(String key) throws Exception {
        return postPublic("/auth/email-verification/confirm", key == null ? Map.of() : Map.of("key", key));
    }

    private ApiResponse resend(String email) throws Exception {
        return postPublic("/auth/email-verification/resend", Map.of("email", email));
    }

    /** Waits for the email carrying a link other than {@code previous}: emails are sent in the background. */
    private String newKeyAfter(String email, String previous) throws Exception {
        Instant deadline = Instant.now().plusSeconds(10);
        while (Instant.now().isBefore(deadline)) {
            String key = keyIn(mailbox().latestTo(email, SUBJECT));
            if (!key.equals(previous)) {
                return key;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("No second verification email to " + email);
    }

    /** Moves the last link's creation back past the resend interval. */
    private void allowResend(String email) {
        jdbcTemplate.update("update email_verification set created_at = created_at - interval 3 minute "
                + "where fk_user_id = (select id from user_info where email = ?)", email);
    }

    private boolean isVerified(String email) {
        return jdbcTemplate.queryForObject("select email_verified_at is not null from user_info where email = ?",
                Boolean.class, email);
    }

    private int links(String email) {
        return jdbcTemplate.queryForObject("select count(*) from email_verification ev join user_info u on u.id = ev.fk_user_id "
                + "where u.email = ?", Integer.class, email);
    }

    private String storedHash(String email) {
        return jdbcTemplate.queryForObject("select key_hash from email_verification ev join user_info u on u.id = ev.fk_user_id "
                + "where u.email = ?", String.class, email);
    }

    private static String keyIn(Mailbox.Email email) {
        Matcher matcher = KEY.matcher(email.text());
        assertThat(matcher.find()).as("verification link in: " + email.text()).isTrue();
        return matcher.group(1);
    }
}
