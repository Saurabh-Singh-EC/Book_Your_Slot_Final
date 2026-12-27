package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.repository.ResetPasswordRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Owns the lifecycle of password reset links: create, look up, check expiry, delete.
 *
 * <p>The key in a link is 32 random bytes; only its SHA-256 hash is stored, the way passwords are stored as hashes,
 * so the table alone gives no working link. Both the expiry time and the expiry check use the application
 * {@link Clock}, so the result does not depend on whether the application and the database run in the same time zone.
 */
@Service
public class ResetPasswordService {

    public static final Duration LINK_VALIDITY = Duration.ofMinutes(30);
    private static final int KEY_BYTES = 32;

    private final SecureRandom random = new SecureRandom();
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

        byte[] bytes = new byte[KEY_BYTES];
        random.nextBytes(bytes);
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        resetPasswordRepository.save(new ResetPassword(email, hash(key), LocalDateTime.now(clock).plus(LINK_VALIDITY)));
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
        return resetPasswordRepository.findByKeyHash(hash(key));
    }

    static String hash(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", e);
        }
    }
}
