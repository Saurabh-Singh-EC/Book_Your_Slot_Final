package com.codeWithSrb.bookyourslot.service;

import com.codeWithSrb.bookyourslot.model.ResetPassword;
import com.codeWithSrb.bookyourslot.repository.ResetPasswordRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static com.codeWithSrb.bookyourslot.enumeration.VerificationType.PASSWORD;

/**
 * Owns the lifecycle of password reset links: create, check expiry, delete.
 *
 * <p>Both the expiry time and the expiry check use the application {@link Clock}, so the result does not
 * depend on whether the application and the database run in the same time zone.
 */
@Service
@Slf4j
public class ResetPasswordService {

    static final Duration LINK_VALIDITY = Duration.ofMinutes(30);

    private final ResetPasswordRepository resetPasswordRepository;
    private final Clock clock;

    public ResetPasswordService(ResetPasswordRepository resetPasswordRepository, Clock clock) {
        this.resetPasswordRepository = resetPasswordRepository;
        this.clock = clock;
    }

    /** Replaces any existing link for the email with a new one, valid for {@link #LINK_VALIDITY}. Returns its URL. */
    @Transactional
    public String createResetLink(String email) {
        deleteExistingResetPasswordLink(email);

        String verificationUrl = getVerificationUrl(UUID.randomUUID().toString(), PASSWORD.getType());
        LocalDateTime expiresAt = LocalDateTime.now(clock).plus(LINK_VALIDITY);
        resetPasswordRepository.save(new ResetPassword(email, verificationUrl, expiresAt));
        return verificationUrl;
    }

    public void deleteExistingResetPasswordLink(String email) {
        resetPasswordRepository.deleteResetPasswordByEmail(email);
    }

    /** True if the link does not exist or its expiry time has passed. A link is still valid at its exact expiry time. */
    public boolean isLinkExpired(String key) {
        return getUserInfoByResetPasswordUrl(key)
                .map(link -> link.getDate().isBefore(LocalDateTime.now(clock)))
                .orElse(true);
    }

    public Optional<ResetPassword> getUserInfoByResetPasswordUrl(String key) {
        return resetPasswordRepository.getUserInfoByResetPasswordUrl(getVerificationUrl(key, PASSWORD.getType()));
    }

    public String getVerificationUrl(String key, String type) {
        return ServletUriComponentsBuilder.fromCurrentContextPath().path("api/v1/booking/verify/" + type + "/" + key).toUriString();
    }
}
