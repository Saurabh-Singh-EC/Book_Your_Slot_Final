package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.mail.AccountDeleted;
import com.tdd.bookyourslot.model.Role;
import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.BookingRepository;
import com.tdd.bookyourslot.repository.EmailVerificationRepository;
import com.tdd.bookyourslot.repository.NotificationRepository;
import com.tdd.bookyourslot.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Deletes a customer's account at their request (the right to erasure, nDSG and GDPR): the person is erased at once,
 * the anonymous booking history stays. Future bookings that can still be cancelled are cancelled, so their seats are
 * sold again; those within {@link BookingService#CANCELLATION_CUTOFF} of the show stay, like any booking then.
 */
@Service
@Slf4j
public class AccountDeletionService {

    static final String WRONG_PASSWORD_MESSAGE = "The password is incorrect. Please try again.";
    static final String ADMIN_MESSAGE = "An admin account cannot be deleted.";

    private final UserRepository userRepository;
    private final BookingRepository bookingRepository;
    private final BookingService bookingService;
    private final NotificationRepository notificationRepository;
    private final EmailVerificationRepository emailVerificationRepository;
    private final ResetPasswordService resetPasswordService;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public AccountDeletionService(UserRepository userRepository, BookingRepository bookingRepository,
                                  BookingService bookingService, NotificationRepository notificationRepository,
                                  EmailVerificationRepository emailVerificationRepository,
                                  ResetPasswordService resetPasswordService, PasswordEncoder passwordEncoder,
                                  ApplicationEventPublisher events, Clock clock) {
        this.userRepository = userRepository;
        this.bookingRepository = bookingRepository;
        this.bookingService = bookingService;
        this.notificationRepository = notificationRepository;
        this.emailVerificationRepository = emailVerificationRepository;
        this.resetPasswordService = resetPasswordService;
        this.passwordEncoder = passwordEncoder;
        this.events = events;
        this.clock = clock;
    }

    /**
     * The password is asked again: a session left open must not be enough for something that cannot be undone.
     * Admins are refused, so the cinema cannot lose its admins (and ADMIN_EMAIL's account would come back at restart).
     */
    @Transactional
    public void deleteAccount(Long userId, String password) {
        // Loaded again, not the copy from the token's request, which may be stale.
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("Authenticated user " + userId + " does not exist."));
        if (!passwordEncoder.matches(password, user.getPassword())) {
            throw ApiException.badRequest(WRONG_PASSWORD_MESSAGE);
        }
        if (user.getRole() == Role.ADMIN) {
            throw ApiException.conflict(ADMIN_MESSAGE);
        }

        LocalDateTime now = LocalDateTime.now(clock);
        List<Long> cancellable = bookingRepository.findConfirmedIdsOfUserStartingFrom(userId,
                now.plus(BookingService.CANCELLATION_CUTOFF));
        cancellable.forEach(bookingId -> bookingService.cancelBooking(bookingId, user));

        notificationRepository.deleteByUserId(userId);
        emailVerificationRepository.deleteByUserId(userId);
        resetPasswordService.deleteLinksOf(user.getEmail());
        // The address from before it is overwritten; AccountMailer emails it once the deletion commits.
        events.publishEvent(new AccountDeleted(userId, user.getEmail()));
        // Nobody knows the random key this hash is made of, so no password can ever match it.
        user.anonymize(passwordEncoder.encode(LinkKeys.newKey()), now);
        userRepository.save(user);
        log.info("Account of user {} deleted; {} future bookings cancelled", userId, cancellable.size());
    }
}
