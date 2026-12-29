package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.repository.ResetPasswordRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;

/**
 * Owns the lifecycle of password reset links: create, look up, check expiry, delete.
 *
 * <p>Only a hash of the key in a link is stored ({@link LinkKeys}). Both the expiry time and the expiry check use the application
 * {@link Clock}, so the result does not depend on whether the application and the database run in the same time zone.
 */
@Service
public class ResetPasswordService {

    public static final Duration LINK_VALIDITY = Duration.ofMinutes(30);

    private final ResetPasswordRepository resetPasswordRepository;
    private final Clock clock;
    private final String linkTemplate;

    public ResetPasswordService(ResetPasswordRepository resetPasswordRepository, Clock clock,
                                @Value("${app.password-reset-link}") String linkTemplate) {
        this.resetPasswordRepository = resetPasswordRepository;
        this.clock = clock;
        this.linkTemplate = linkTemplate;
    }

    /** Replaces any earlier link of this email and returns the new link; the key appears only in the returned URL. */
    @Transactional
    public String createResetLink(String email) {
        deleteLinksOf(email);

        String key = LinkKeys.newKey();
        resetPasswordRepository.save(new ResetPassword(email, LinkKeys.hash(key), LocalDateTime.now(clock).plus(LINK_VALIDITY)));
        return linkTemplate.replace("{key}", key);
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
