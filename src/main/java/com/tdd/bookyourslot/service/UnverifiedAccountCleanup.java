package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.EmailVerificationRepository;
import com.tdd.bookyourslot.repository.ResetPasswordRepository;
import com.tdd.bookyourslot.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Removes accounts whose email was never verified {@link #KEEP_UNVERIFIED} after the last verification email: they
 * cannot log in, but they hold personal data for no purpose (nDSG) and keep the address taken. They have no bookings
 * or notifications, so they are deleted, not anonymized. Admins and accounts with anything attached are never touched.
 * They get no email: the address was never confirmed and may be a stranger's.
 */
@Service
@Slf4j
public class UnverifiedAccountCleanup {

    public static final Duration KEEP_UNVERIFIED = Duration.ofDays(7);

    private final UserRepository userRepository;
    private final EmailVerificationRepository emailVerificationRepository;
    private final ResetPasswordRepository resetPasswordRepository;
    private final Clock clock;

    public UnverifiedAccountCleanup(UserRepository userRepository, EmailVerificationRepository emailVerificationRepository,
                                    ResetPasswordRepository resetPasswordRepository, Clock clock) {
        this.userRepository = userRepository;
        this.emailVerificationRepository = emailVerificationRepository;
        this.resetPasswordRepository = resetPasswordRepository;
        this.clock = clock;
    }

    /**
     * Daily at 3:00 cinema time. Every copy of the app runs it; deleting what another copy already deleted changes
     * nothing. The delete checks again that each account is still unverified and has no newer link, so one verified
     * or sent a new link meanwhile stays. Returns how many accounts were removed.
     */
    @Scheduled(cron = "0 0 3 * * *", zone = "${app.time-zone}")
    @Transactional
    public int removeUnverifiedAccounts() {
        LocalDateTime sentUntil = LocalDateTime.now(clock).minus(KEEP_UNVERIFIED);
        List<User> candidates = userRepository.findUnverifiedWithoutEmailSince(sentUntil);
        if (candidates.isEmpty()) {
            return 0;
        }
        List<Long> ids = candidates.stream().map(User::getId).toList();
        emailVerificationRepository.deleteOfUsersSentUntil(ids, sentUntil);
        int removed = userRepository.deleteUnverifiedWithoutLink(ids);
        resetPasswordRepository.deleteOrphanedLinksOf(candidates.stream().map(User::getEmail).toList());
        log.info("Removed {} accounts whose email was not verified within {} days", removed, KEEP_UNVERIFIED.toDays());
        return removed;
    }
}
