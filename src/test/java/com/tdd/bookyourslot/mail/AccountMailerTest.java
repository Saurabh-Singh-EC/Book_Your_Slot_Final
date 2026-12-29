package com.tdd.bookyourslot.mail;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class AccountMailerTest {

    private static final String EMAIL = "alice@example.com";
    private static final String LINK = "https://app.example/reset?key=secret-key";

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final AccountMailer mailer = new AccountMailer(mailSender, "BookYourSlot <no-reply@example.com>");
    private final Logger logger = (Logger) LoggerFactory.getLogger(AccountMailer.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void stopCapturing() {
        logger.detachAppender(logs);
    }

    @Test
    void aFailedEmailIsLoggedWithoutTheAddressOrTheLink() {
        // Mail servers' errors often name the recipient.
        doThrow(new MailSendException("550 Mailbox unavailable: " + EMAIL)).when(mailSender).send(any(SimpleMailMessage.class));

        mailer.send(new PasswordResetRequested(42L, EMAIL, LINK));

        assertThat(logs.list).filteredOn(event -> event.getLevel() == Level.ERROR)
                .singleElement()
                .satisfies(event -> assertThat(event.getFormattedMessage())
                        .isEqualTo("Password reset email for user 42 could not be sent (MailSendException)"));
        assertThat(logs.list).filteredOn(event -> event.getLevel().isGreaterOrEqual(Level.INFO))
                .allSatisfy(event -> assertThat(event.getFormattedMessage()).doesNotContain(EMAIL, "secret-key"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"no-reply@example.com", "BookYourSlot <no-reply@example.com>", "\"BookYourSlot E2E\" <no-reply@bookyourslot.test>"})
    void aValidSenderIsAccepted(String from) {
        assertThat(AccountMailer.validSender(from)).isEqualTo(from);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "no-reply", "no-reply@", "BookYourSlot <no-reply@example.com", "BookYourSlot no-reply@example.com",
            "a@b@example.com"})
    void anInvalidSenderStopsTheStartup(String from) {
        assertThatThrownBy(() -> new AccountMailer(mailSender, from))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("MAIL_FROM is not a valid email address");
    }

    @Test
    void theEventNeverPrintsTheAddressOrTheLink() {
        assertThat(new PasswordResetRequested(42L, EMAIL, LINK).toString())
                .isEqualTo("PasswordResetRequested[userId=42]")
                .doesNotContain(EMAIL, "secret-key");
    }
}
