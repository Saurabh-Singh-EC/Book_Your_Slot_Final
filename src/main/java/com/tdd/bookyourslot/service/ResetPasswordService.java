package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.mail.PasswordResetRequested;
import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.ResetPasswordRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Owns the lifecycle of password reset links: create and email, look up, check expiry, delete.
 *
 * <p>Only a hash of the key in a link is stored ({@link LinkKeys}). Both the expiry time and the expiry check use the application
 * {@link Clock}, so the result does not depend on whether the application and the database run in the same time zone.
 */
@Service
@Slf4j
public class ResetPasswordService {

    public static final Duration LINK_VALIDITY = Duration.ofMinutes(30);

    private final ResetPasswordRepository resetPasswordRepository;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final String linkTemplate;

    public ResetPasswordService(ResetPasswordRepository resetPasswordRepository, ApplicationEventPublisher events,
                                Clock clock, @Value("${app.password-reset-link}") String linkTemplate) {
        this.resetPasswordRepository = resetPasswordRepository;
        this.events = events;
        this.clock = clock;
        this.linkTemplate = linkTemplate;
    }

    /**
     * Replaces any earlier link of the user; the email is sent by AccountMailer once this transaction commits. The key
     * appears only in the emailed link, never in the log.
     */
    @Transactional
    public void sendLink(User user) {
        deleteLinksOf(user.getEmail());
        String key = LinkKeys.newKey();
        resetPasswordRepository.save(new ResetPassword(user.getEmail(), LinkKeys.hash(key), LocalDateTime.now(clock).plus(LINK_VALIDITY)));
        events.publishEvent(new PasswordResetRequested(user.getId(), user.getEmail(), linkTemplate.replace("{key}", key)));
        log.info("Password reset link created for user {}", user.getId());
    }

    public void deleteLinksOf(String email) {
        resetPasswordRepository.deleteByEmail(email);
    }

    /** True if the link does not exist or has expired. */
    public boolean isLinkExpired(String key) {
        return findLink(key).map(this::isExpired).orElse(true);
    }

    /** A link is still valid at its exact expiry time. */
    public boolean isExpired(ResetPassword link) {
        return link.getExpiresAt().isBefore(LocalDateTime.now(clock));
    }

    public Optional<ResetPassword> findLink(String key) {
        return resetPasswordRepository.findByKeyHash(LinkKeys.hash(key));
    }
}
