package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.mail.EmailVerificationRequested;
import com.tdd.bookyourslot.model.EmailVerification;
import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.EmailVerificationRepository;
import com.tdd.bookyourslot.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * Proves that an account's email address belongs to the person who registered it: a link valid for
 * {@link #LINK_VALIDITY}, usable once, emailed after registration; a new link replaces the old one (one per user). Only a hash of the
 * key is stored ({@link LinkKeys}).
 */
@Service
@Slf4j
public class EmailVerificationService {

    public static final Duration LINK_VALIDITY = Duration.ofHours(24);
    /** A new link at most this often per account, so nobody can flood a mailbox or the mail quota. */
    public static final Duration RESEND_INTERVAL = Duration.ofMinutes(2);
    static final String INVALID_LINK_MESSAGE = "This verification link is invalid or has expired. Please request a new one.";

    private final EmailVerificationRepository repository;
    private final UserRepository userRepository;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final String linkTemplate;

    public EmailVerificationService(EmailVerificationRepository repository, UserRepository userRepository,
                                    ApplicationEventPublisher events, Clock clock,
                                    @Value("${app.email-verification-link}") String linkTemplate) {
        this.repository = repository;
        this.userRepository = userRepository;
        this.events = events;
        this.clock = clock;
        this.linkTemplate = linkTemplate;
    }

    /** The first link of a new account; the email is sent by AccountMailer once this transaction commits. */
    @Transactional
    public void sendFirstLink(User user) {
        String key = LinkKeys.newKey();
        LocalDateTime now = LocalDateTime.now(clock);
        repository.save(new EmailVerification(user, LinkKeys.hash(key), now, now.plus(LINK_VALIDITY)));
        publish(user, key);
    }

    /**
     * A new link for an unverified account, unless one was sent less than {@link #RESEND_INTERVAL} ago. The check and
     * the replacement are one conditional update, so requests arriving together send one email, not one each.
     */
    @Transactional
    public void resendLink(User user) {
        if (user.isEmailVerified()) {
            return;
        }
        String key = LinkKeys.newKey();
        LocalDateTime now = LocalDateTime.now(clock);
        int replaced = repository.replaceIfCreatedUntil(user.getId(), LinkKeys.hash(key), now, now.plus(LINK_VALIDITY),
                now.minus(RESEND_INTERVAL));
        if (replaced == 1) {
            publish(user, key);
        } else if (!repository.existsByUserId(user.getId())) {
            // Registered on the version before email verification, during an update: there is no link to replace.
            sendFirstLink(user);
        }
    }

    /** Verifies the account the link belongs to; the link then stops working. A link is valid at its exact expiry time. */
    @Transactional
    public void confirm(String key) {
        EmailVerification link = repository.findByKeyHash(LinkKeys.hash(key))
                .filter(found -> !found.getExpiresAt().isBefore(LocalDateTime.now(clock)))
                .orElseThrow(() -> ApiException.badRequest(INVALID_LINK_MESSAGE));
        markVerified(link.getUser());
        log.info("Email verified for user {}", link.getUser().getId());
    }

    /** For a proof other than the link (a completed password reset, the operator's ADMIN_EMAIL): no email is sent. */
    @Transactional
    public void markVerified(User user) {
        if (!user.isEmailVerified()) {
            user.setEmailVerifiedAt(LocalDateTime.now(clock));
            userRepository.save(user);
        }
        repository.deleteByUserId(user.getId());
    }

    private void publish(User user, String key) {
        events.publishEvent(new EmailVerificationRequested(user.getId(), user.getEmail(), linkTemplate.replace("{key}", key)));
        log.info("Email verification link created for user {}", user.getId());
    }
}
