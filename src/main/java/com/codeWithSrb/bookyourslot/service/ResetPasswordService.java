package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.model.ResetPassword;
import com.codeWithSrb.bookyourslot.repository.ResetPasswordRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Owns the lifecycle of password reset links: create, look up, check expiry, delete.
 *
 * <p>Both the expiry time and the expiry check use the application {@link Clock}, so the result does not
 * depend on whether the application and the database run in the same time zone.
 */
@Service
public class ResetPasswordService {

    static final Duration LINK_VALIDITY = Duration.ofMinutes(30);
    private static final String VERIFY_PATH = "api/v1/booking/verify/password/";

    private final ResetPasswordRepository resetPasswordRepository;
    private final Clock clock;

    public ResetPasswordService(ResetPasswordRepository resetPasswordRepository, Clock clock) {
        this.resetPasswordRepository = resetPasswordRepository;
        this.clock = clock;
    }

    /** Replaces any existing link for the email with a new one, valid for {@link #LINK_VALIDITY}. Returns its URL. */
    @Transactional
    public String createResetLink(String email) {
        deleteLinksOf(email);

        String url = urlFor(UUID.randomUUID().toString());
        resetPasswordRepository.save(new ResetPassword(email, url, LocalDateTime.now(clock).plus(LINK_VALIDITY)));
        return url;
    }

    public void deleteLinksOf(String email) {
        resetPasswordRepository.deleteByEmail(email);
    }

    /** True if the link does not exist or its expiry time has passed. A link is still valid at its exact expiry time. */
    public boolean isLinkExpired(String key) {
        return findLink(key)
                .map(link -> link.getExpiresAt().isBefore(LocalDateTime.now(clock)))
                .orElse(true);
    }

    public Optional<ResetPassword> findLink(String key) {
        return resetPasswordRepository.findByResetUrl(urlFor(key));
    }

    private static String urlFor(String key) {
        return ServletUriComponentsBuilder.fromCurrentContextPath().path(VERIFY_PATH + key).toUriString();
    }
}
