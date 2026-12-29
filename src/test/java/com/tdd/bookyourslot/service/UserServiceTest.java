package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.user.ChangePasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.PasswordResetConfirmRequestDTO;
import com.tdd.bookyourslot.dto.user.RegisterRequestDTO;
import com.tdd.bookyourslot.dto.user.UpdateProfileRequestDTO;
import com.tdd.bookyourslot.dto.user.UserResponseDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.mail.PasswordResetRequested;
import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.UserRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.CannotCreateTransactionException;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    private static final String EMAIL = "alice@test.com";
    private static final String KEY = "reset-key";

    @Mock private UserRepository userRepository;
    @Mock private ResetPasswordService resetPasswordService;
    @Mock private EmailVerificationService emailVerificationService;
    @Mock private ApplicationEventPublisher events;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4); // low cost keeps tests fast
    private UserService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new UserService(userRepository, passwordEncoder, resetPasswordService, emailVerificationService, events);
        user = new User("Alice", "T", EMAIL, passwordEncoder.encode("OldPass1!"), "address");
    }

    @Test
    void aResetLinkIsHandedToTheMailerNotLogged() {
        User user = new User("Alice", "T", EMAIL, "hash", "address");
        when(resetPasswordService.createResetLink(EMAIL)).thenReturn("https://app.example/reset?key=abc");

        service.generateResetPasswordLink(user);

        verify(events).publishEvent(new PasswordResetRequested(user.getId(), EMAIL, "https://app.example/reset?key=abc"));
    }

    @Test
    void registerRejectsAnEmailThatIsAlreadyUsed() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        RegisterRequestDTO request = new RegisterRequestDTO("Alice", "T", EMAIL, "Passw0rd!-2030", "address");

        assertApiError(() -> service.registerNewUser(request), HttpStatus.CONFLICT, "Email already used");
        verify(userRepository, never()).save(any());
    }

    @Test
    void updateProfileChangesNameAndAddressOnTheStoredUserOnly() {
        user.setTokenVersion(3);
        String passwordHash = user.getPassword();
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));

        UserResponseDTO response = service.updateProfile(7L, new UpdateProfileRequestDTO("Alicia", "Tan", "2 New Street"));

        assertThat(response.firstName()).isEqualTo("Alicia");
        assertThat(response.lastName()).isEqualTo("Tan");
        assertThat(response.address()).isEqualTo("2 New Street");
        assertThat(user.getEmail()).isEqualTo(EMAIL);
        assertThat(user.getPassword()).isEqualTo(passwordHash);
        assertThat(user.getTokenVersion()).isEqualTo(3);
    }

    @Test
    void registerTurnsADuplicateEmailRaceIntoAConflict() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        // Another registration with the same email committed between the check and the insert.
        when(userRepository.save(any())).thenThrow(constraintViolation(ConstraintKind.UNIQUE, "user_info.uk_user_info_email"));
        RegisterRequestDTO request = new RegisterRequestDTO("Alice", "T", EMAIL, "Passw0rd!-2030", "address");

        assertApiError(() -> service.registerNewUser(request), HttpStatus.CONFLICT, "Email already used");
    }

    @Test
    void registerDoesNotCallOtherConstraintErrorsADuplicateEmail() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        DataIntegrityViolationException notNull = constraintViolation(ConstraintKind.NOT_NULL, null);
        when(userRepository.save(any())).thenThrow(notNull);
        RegisterRequestDTO request = new RegisterRequestDTO("Alice", "T", EMAIL, "Passw0rd!-2030", "address");

        assertThatThrownBy(() -> service.registerNewUser(request)).isSameAs(notNull);
    }

    @Test
    void registerLetsADatabaseFailureThroughSoItIsAnsweredWith503() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        CannotCreateTransactionException databaseDown = new CannotCreateTransactionException("Connection refused");
        when(userRepository.save(any())).thenThrow(databaseDown);
        RegisterRequestDTO request = new RegisterRequestDTO("Alice", "T", EMAIL, "Passw0rd!-2030", "address");

        assertThatThrownBy(() -> service.registerNewUser(request)).isSameAs(databaseDown);
    }

    @Nested
    class ChangePasswordWhenLoggedIn {

        @Test
        void rejectsWrongOldPassword() {
            assertApiError(() -> service.renewLoggedInUserPassword(change("WrongOld", "New1!", "New1!"), user),
                    HttpStatus.BAD_REQUEST, "old password is incorrect");
            verify(userRepository, never()).save(any());
        }

        @Test
        void rejectsMismatchedNewPasswords() {
            assertApiError(() -> service.renewLoggedInUserPassword(change("OldPass1!", "New1!", "Other1!"), user),
                    HttpStatus.BAD_REQUEST, "do not match");
            verify(userRepository, never()).save(any());
        }

        @Test
        void storesTheNewPasswordHashed() {
            service.renewLoggedInUserPassword(change("OldPass1!", "New1!", "New1!"), user);

            verify(userRepository).save(user);
            assertThat(passwordEncoder.matches("New1!", user.getPassword())).isTrue();
            assertThat(user.getTokenVersion()).as("existing sessions are signed out").isEqualTo(1);
        }

        private ChangePasswordRequestDTO change(String oldPassword, String newPassword, String confirm) {
            return new ChangePasswordRequestDTO(oldPassword, newPassword, confirm);
        }
    }

    @Nested
    class ResetPasswordWithLink {

        private final ResetPassword link = new ResetPassword(EMAIL, "hash-of-the-key", LocalDateTime.now().plusMinutes(30));

        @Test
        void rejectsUnknownKey() {
            when(resetPasswordService.findLink(KEY)).thenReturn(Optional.empty());

            assertApiError(() -> service.renewNotLoggedInUserPassword(reset("New1!", "New1!")),
                    HttpStatus.BAD_REQUEST, "Unable to reset password");
            verify(userRepository, never()).save(any());
        }

        @Test
        void rejectsExpiredLink() {
            when(resetPasswordService.findLink(KEY)).thenReturn(Optional.of(link));
            when(resetPasswordService.isExpired(link)).thenReturn(true);

            assertApiError(() -> service.renewNotLoggedInUserPassword(reset("New1!", "New1!")),
                    HttpStatus.BAD_REQUEST, "expired");
            verify(userRepository, never()).save(any());
            verify(resetPasswordService, never()).deleteLinksOf(any());
        }

        @Test
        void rejectsMismatchedPasswordsBeforeTouchingTheLink() {
            assertApiError(() -> service.renewNotLoggedInUserPassword(reset("New1!", "Other1!")),
                    HttpStatus.BAD_REQUEST, "do not match");
            verifyNoInteractions(resetPasswordService);
        }

        @Test
        void changesPasswordAndDeletesTheLink() {
            when(resetPasswordService.findLink(KEY)).thenReturn(Optional.of(link));
            when(resetPasswordService.isExpired(link)).thenReturn(false);
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));

            service.renewNotLoggedInUserPassword(reset("New1!", "New1!"));

            verify(userRepository).save(user);
            assertThat(passwordEncoder.matches("New1!", user.getPassword())).isTrue();
            assertThat(user.getTokenVersion()).as("existing sessions are signed out").isEqualTo(1);
            verify(resetPasswordService).deleteLinksOf(EMAIL);
        }

        @Test
        void aLinkWithoutAnAccountIsABugNotAClientError() {
            when(resetPasswordService.findLink(KEY)).thenReturn(Optional.of(link));
            when(resetPasswordService.isExpired(link)).thenReturn(false);
            when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.renewNotLoggedInUserPassword(reset("New1!", "New1!")))
                    .isInstanceOf(IllegalStateException.class);
        }

        @Test
        void verifyRejectsExpiredLink() {
            when(resetPasswordService.isLinkExpired(KEY)).thenReturn(true);

            assertApiError(() -> service.verifyPasswordKey(KEY), HttpStatus.BAD_REQUEST, "expired");
        }

        private PasswordResetConfirmRequestDTO reset(String newPassword, String confirm) {
            return new PasswordResetConfirmRequestDTO(KEY, newPassword, confirm);
        }
    }

    private static void assertApiError(Runnable call, HttpStatus status, String messagePart) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(status))
                .hasMessageContaining(messagePart);
    }

    /** As Spring hands it over from a JPA insert: Hibernate's exception, with the constraint's kind and name, inside. */
    private static DataIntegrityViolationException constraintViolation(ConstraintKind kind, String constraintName) {
        return new DataIntegrityViolationException("could not execute statement",
                new ConstraintViolationException("constraint violated", new SQLException(), "insert into user_info", kind, constraintName));
    }
}
