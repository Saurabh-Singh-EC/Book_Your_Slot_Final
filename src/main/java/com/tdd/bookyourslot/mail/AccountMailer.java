package com.tdd.bookyourslot.mail;

import com.tdd.bookyourslot.service.EmailVerificationService;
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
 * Emails about an account: the password reset link, the email verification link, and the notice that the account was
 * deleted. Sent after the change is committed and in the background, so a request answers just as fast whether or not the email has an account (no
 * way to discover accounts by timing), and a mail outage does not fail the request. Neither the link nor the address
 * is logged.
 */
@Component
@Slf4j
public class AccountMailer {

    static final String RESET_SUBJECT = "Reset your BookYourSlot password";
    static final String VERIFICATION_SUBJECT = "Confirm your email address for BookYourSlot";
    static final String DELETED_SUBJECT = "Your BookYourSlot account was deleted";

    private final JavaMailSender mailSender;
    private final String from;

    public AccountMailer(JavaMailSender mailSender, @Value("${app.mail-from}") String from) {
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
        send(request.userId(), request.email(), "Password reset", RESET_SUBJECT, """
                Someone asked to reset the password of your BookYourSlot account.

                To choose a new password, open this link within %d minutes:
                %s

                If you did not ask for this, ignore this email: your password stays the same.
                """.formatted(ResetPasswordService.LINK_VALIDITY.toMinutes(), request.link()));
    }

    @Async
    @TransactionalEventListener
    public void send(EmailVerificationRequested request) {
        send(request.userId(), request.email(), "Verification", VERIFICATION_SUBJECT, """
                Welcome to BookYourSlot!

                To confirm that this is your email address, open this link within %d hours:
                %s

                If you did not create an account, ignore this email.
                """.formatted(EmailVerificationService.LINK_VALIDITY.toHours(), request.link()));
    }

    /** Also warns the real owner if someone else deleted the account with their password. */
    @Async
    @TransactionalEventListener
    public void send(AccountDeleted deleted) {
        send(deleted.userId(), deleted.email(), "Account deleted", DELETED_SUBJECT, """
                Your BookYourSlot account and the personal data in it were deleted, as requested.
                Bookings that could still be cancelled were cancelled.

                If you did not delete it yourself, someone knew your password.
                The account cannot be restored, but you can register again with this address.
                Change this password wherever else you use it.
                """);
    }

    private void send(Long userId, String to, String kind, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);
        try {
            mailSender.send(message);
            log.info("{} email sent for user {}", kind, userId);
        } catch (MailException e) {
            // The error's text can contain the recipient's address: only its type at ERROR, the details at DEBUG.
            log.error("{} email for user {} could not be sent ({})", kind, userId, e.getClass().getSimpleName());
            log.debug("{} email for user {} failed", kind, userId, e);
        }
    }
}
