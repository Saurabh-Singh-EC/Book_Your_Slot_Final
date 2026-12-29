package com.tdd.bookyourslot.mail;

import com.tdd.bookyourslot.service.ResetPasswordService;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Emails the reset link. Sent after the link is committed and in the background, so the request answers just as
 * fast whether or not the email has an account (no way to discover accounts by timing), and a mail outage does
 * not fail the request. Neither the link nor the address is logged.
 */
@Component
@Slf4j
public class PasswordResetMailer {

    static final String SUBJECT = "Reset your BookYourSlot password";

    private final JavaMailSender mailSender;
    private final String from;

    public PasswordResetMailer(JavaMailSender mailSender, @Value("${app.mail-from}") String from) {
        this.mailSender = mailSender;
        this.from = validSender(from);
    }

    /**
     * Stops the app at startup on a wrong sender: otherwise it would start normally and every email would fail in
     * the background. Parsed by the mail library itself, strictly, so it fails exactly where sending would.
     */
    static String validSender(String from) {
        try {
            if (from == null || from.isBlank()) {
                throw new AddressException("empty");
            }
            new InternetAddress(from, true);
            return from;
        } catch (AddressException e) {
            throw new IllegalStateException("MAIL_FROM is not a valid email address: '" + from
                    + "'. Expected e.g. 'BookYourSlot <no-reply@example.com>' or 'no-reply@example.com'.", e);
        }
    }

    @Async
    @TransactionalEventListener
    public void send(PasswordResetRequested request) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(request.email());
        message.setSubject(SUBJECT);
        message.setText("""
                Someone asked to reset the password of your BookYourSlot account.

                To choose a new password, open this link within %d minutes:
                %s

                If you did not ask for this, ignore this email: your password stays the same.
                """.formatted(ResetPasswordService.LINK_VALIDITY.toMinutes(), request.link()));
        try {
            mailSender.send(message);
            log.info("Password reset email sent for user {}", request.userId());
        } catch (MailException e) {
            // The error's text can contain the recipient's address: only its type at ERROR, the details at DEBUG.
            log.error("Password reset email for user {} could not be sent ({})", request.userId(), e.getClass().getSimpleName());
            log.debug("Password reset email for user {} failed", request.userId(), e);
        }
    }
}
