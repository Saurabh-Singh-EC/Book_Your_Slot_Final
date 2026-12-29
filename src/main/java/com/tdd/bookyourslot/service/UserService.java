package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.user.ChangePasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.PasswordResetConfirmRequestDTO;
import com.tdd.bookyourslot.dto.user.UserResponseDTO;
import com.tdd.bookyourslot.dto.user.RegisterRequestDTO;
import com.tdd.bookyourslot.dto.user.UpdateProfileRequestDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.mail.AccountMailer;
import com.tdd.bookyourslot.mail.PasswordResetRequested;
import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@Slf4j
public class UserService {

    private static final String PASSWORD_RESET_LINK_EXPIRED_MESSAGE = "Password reset link is expired. Please reset your password again.";
    private static final String NEW_PASSWORD_MISMATCH_ERROR_MESSAGE = "The new password and confirmation password do not match. Please try again.";
    private static final String EMAIL_ALREADY_USED_ERROR_MESSAGE = "Email already used. Please use a new email and try again.";
    private static final String OLD_PASSWORD_MISMATCH_ERROR_MESSAGE = "The old password is incorrect. Please try again.";
    /** The unique key on user_info.email, created in V1__create_schema.sql. */
    private static final String EMAIL_UNIQUE_KEY = "uk_user_info_email";
    private static final String UNABLE_TO_RESET_PASSWORD = "Unable to reset password. Please try again.";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final ResetPasswordService resetPasswordService;
    private final EmailVerificationService emailVerificationService;
    private final ApplicationEventPublisher events;

    public UserService(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           ResetPasswordService resetPasswordService,
                           EmailVerificationService emailVerificationService,
                           ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.resetPasswordService = resetPasswordService;
        this.emailVerificationService = emailVerificationService;
        this.events = events;
    }

    /** The new account gets an email with a verification link. */
    @Transactional
    public UserResponseDTO registerNewUser(RegisterRequestDTO request) {
        User user = save(request);
        emailVerificationService.sendFirstLink(user);
        return UserResponseDTO.from(user);
    }

    /** For the ADMIN_EMAIL account the app creates itself: the operator chose the address, so it needs no link. */
    @Transactional
    public UserResponseDTO registerVerifiedUser(RegisterRequestDTO request) {
        User user = save(request);
        emailVerificationService.markVerified(user);
        return UserResponseDTO.from(user);
    }

    private User save(RegisterRequestDTO request) {
        if (findUserByEmail(request.email()).isPresent()) {
            throw ApiException.conflict(EMAIL_ALREADY_USED_ERROR_MESSAGE);
        }
        User userInfo = new User(request.firstName(), request.lastName(), request.email(),
                passwordEncoder.encode(request.password()), request.address());

        try {
            return userRepository.save(userInfo);
        } catch (DataIntegrityViolationException e) {
            // Someone registered the same email at the same moment: the unique key on email refused the second one.
            // Any other constraint error is not about the email and goes to CentralExceptionHandler.
            if (isDuplicateEmail(e)) {
                throw ApiException.conflict(EMAIL_ALREADY_USED_ERROR_MESSAGE);
            }
            throw e;
        }
    }

    /**
     * Spring's JPA translation does not tell a duplicate key from other constraint errors, but Hibernate names the
     * constraint (MySQL prefixes the table: user_info.uk_user_info_email).
     */
    private static boolean isDuplicateEmail(DataIntegrityViolationException exception) {
        return exception.getCause() instanceof ConstraintViolationException violation
                && violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE
                && violation.getConstraintName() != null
                && violation.getConstraintName().endsWith(EMAIL_UNIQUE_KEY);
    }

    public Optional<User> findUserByEmail(String email) {
        return userRepository.findByEmail(email);
    }

    /** The link is emailed by {@link AccountMailer} once this transaction commits; it is never logged. */
    @Transactional
    public void generateResetPasswordLink(User userInfo) {
        String link = resetPasswordService.createResetLink(userInfo.getEmail());
        events.publishEvent(new PasswordResetRequested(userInfo.getId(), userInfo.getEmail(), link));
        log.info("Password reset link created for user {}", userInfo.getId());
    }

    /** Only says whether the link can still be used: whoever holds a link learns nothing about the account. */
    @Transactional(readOnly = true)
    public void verifyPasswordKey(String key) {
        if (resetPasswordService.isLinkExpired(key)) {
            throw ApiException.badRequest(PASSWORD_RESET_LINK_EXPIRED_MESSAGE);
        }
    }

    @Transactional
    public void renewNotLoggedInUserPassword(PasswordResetConfirmRequestDTO request) {
        validateNewPassword(request.newPassword(), request.confirmNewPassword());

        ResetPassword link = resetPasswordService.findLink(request.key())
                .orElseThrow(() -> ApiException.badRequest(UNABLE_TO_RESET_PASSWORD));
        // Same expiry rule as the verify endpoint: the link must still be valid when the new password is submitted.
        if (resetPasswordService.isExpired(link)) {
            throw ApiException.badRequest(PASSWORD_RESET_LINK_EXPIRED_MESSAGE);
        }

        User userInfo = findUserByEmail(link.getEmail())
                .orElseThrow(() -> new IllegalStateException("Reset link " + link.getId() + " belongs to no account."));
        updatePassword(userInfo, request.newPassword());
        resetPasswordService.deleteLinksOf(userInfo.getEmail());
        // Opening the emailed reset link proves the inbox is theirs, just like a verification link.
        emailVerificationService.markVerified(userInfo);
    }

    /**
     * Loads the user again rather than saving the one from the token's request: that copy may be stale, and saving it
     * would put back an older password or token version.
     */
    @Transactional
    public UserResponseDTO updateProfile(Long userId, UpdateProfileRequestDTO request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalStateException("Authenticated user " + userId + " does not exist."));
        user.setFirstName(request.firstName());
        user.setLastName(request.lastName());
        user.setAddress(request.address());
        return UserResponseDTO.from(user);
    }

    @Transactional
    public void renewLoggedInUserPassword(ChangePasswordRequestDTO request, User userInfo) {
        if (!passwordEncoder.matches(request.oldPassword(), userInfo.getPassword())) {
            throw ApiException.badRequest(OLD_PASSWORD_MISMATCH_ERROR_MESSAGE);
        }
        validateNewPassword(request.newPassword(), request.confirmNewPassword());
        updatePassword(userInfo, request.newPassword());
    }

    private static void validateNewPassword(String newPassword, String confirmNewPassword) {
        if (!newPassword.equals(confirmNewPassword)) {
            throw ApiException.badRequest(NEW_PASSWORD_MISMATCH_ERROR_MESSAGE);
        }
    }

    /** Also signs out every existing session: tokens issued with the previous token version are refused. */
    private void updatePassword(User userInfo, String newPassword) {
        userInfo.setPassword(passwordEncoder.encode(newPassword));
        userInfo.setTokenVersion(userInfo.getTokenVersion() + 1);
        userRepository.save(userInfo);
    }
}
