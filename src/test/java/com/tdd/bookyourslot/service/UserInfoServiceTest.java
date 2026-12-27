package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.user.ResetLoggedInUserPasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.ResetNotLoggedInUserPasswordDTO;
import com.tdd.bookyourslot.dto.user.UserInfoRegisterDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.mail.PasswordResetRequested;
import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.model.Role;
import com.tdd.bookyourslot.model.UserInfo;
import com.tdd.bookyourslot.repository.UserRepository;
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

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserInfoServiceTest {

    private static final String EMAIL = "alice@test.com";
    private static final String KEY = "reset-key";

    @Mock private UserRepository userRepository;
    @Mock private RoleService roleService;
    @Mock private UserRoleService userRoleService;
    @Mock private ResetPasswordService resetPasswordService;
    @Mock private ApplicationEventPublisher events;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4); // low cost keeps tests fast
    private UserInfoService service;
    private UserInfo user;

    @BeforeEach
    void setUp() {
        service = new UserInfoService(userRepository, passwordEncoder, roleService, userRoleService, resetPasswordService, events);
        user = new UserInfo("Alice", "T", EMAIL, passwordEncoder.encode("OldPass1!"), "address");
    }

    @Test
    void aResetLinkIsHandedToTheMailerNotLogged() {
        UserInfo user = new UserInfo("Alice", "T", EMAIL, "hash", "address");
        when(resetPasswordService.createResetLink(EMAIL)).thenReturn("https://app.example/reset?key=abc");

        service.generateResetPasswordLink(user);

        verify(events).publishEvent(new PasswordResetRequested(user.getId(), EMAIL, "https://app.example/reset?key=abc"));
    }

    @Test
    void aMissingUserRoleIsABugNotAClientError() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(roleService.getRoleByName("USER")).thenReturn(Optional.empty());
        UserInfoRegisterDTO request = new UserInfoRegisterDTO("Alice", "T", EMAIL, "Passw0rd!-2030", "address");

        assertThatThrownBy(() -> service.registerNewUser(request)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void registerRejectsAnEmailThatIsAlreadyUsed() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(user));
        UserInfoRegisterDTO request = new UserInfoRegisterDTO("Alice", "T", EMAIL, "Passw0rd!-2030", "address");

        assertApiError(() -> service.registerNewUser(request), HttpStatus.CONFLICT, "Email already used");
        verifyNoInteractions(userRoleService);
    }

    @Test
    void registerTurnsADuplicateEmailRaceIntoAConflict() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(roleService.getRoleByName("USER")).thenReturn(Optional.of(new Role("USER", "USER:READ")));
        // Another registration with the same email committed between the check and the insert.
        when(userRoleService.saveNewUserRole(any())).thenThrow(new DataIntegrityViolationException("Duplicate entry"));
        UserInfoRegisterDTO request = new UserInfoRegisterDTO("Alice", "T", EMAIL, "Passw0rd!-2030", "address");

        assertApiError(() -> service.registerNewUser(request), HttpStatus.CONFLICT, "Email already used");
    }

    @Test
    void registerLetsADatabaseFailureThroughSoItIsAnsweredWith503() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(roleService.getRoleByName("USER")).thenReturn(Optional.of(new Role("USER", "USER:READ")));
        CannotCreateTransactionException databaseDown = new CannotCreateTransactionException("Connection refused");
        when(userRoleService.saveNewUserRole(any())).thenThrow(databaseDown);
        UserInfoRegisterDTO request = new UserInfoRegisterDTO("Alice", "T", EMAIL, "Passw0rd!-2030", "address");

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

        private ResetLoggedInUserPasswordRequestDTO change(String oldPassword, String newPassword, String confirm) {
            ResetLoggedInUserPasswordRequestDTO dto = new ResetLoggedInUserPasswordRequestDTO();
            dto.setOldPassword(oldPassword);
            dto.setNewPassword(newPassword);
            dto.setConfirmNewPassword(confirm);
            return dto;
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

        private ResetNotLoggedInUserPasswordDTO reset(String newPassword, String confirm) {
            ResetNotLoggedInUserPasswordDTO dto = new ResetNotLoggedInUserPasswordDTO();
            dto.setKey(KEY);
            dto.setNewPassword(newPassword);
            dto.setConfirmNewPassword(confirm);
            return dto;
        }
    }

    private static void assertApiError(Runnable call, HttpStatus status, String messagePart) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(status))
                .hasMessageContaining(messagePart);
    }
}
