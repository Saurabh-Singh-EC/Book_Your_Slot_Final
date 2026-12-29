package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.EmailVerificationRepository;
import com.tdd.bookyourslot.repository.ResetPasswordRepository;
import com.tdd.bookyourslot.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UnverifiedAccountCleanupTest {

    // A zone far from UTC: the time rule must not depend on where the app or the database runs.
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 8, 3, 0);
    private static final LocalDateTime SEVEN_DAYS_AGO = LocalDateTime.of(2030, 1, 1, 3, 0);

    @Mock private UserRepository userRepository;
    @Mock private EmailVerificationRepository emailVerificationRepository;
    @Mock private ResetPasswordRepository resetPasswordRepository;
    private UnverifiedAccountCleanup cleanup;

    @BeforeEach
    void setUp() {
        cleanup = new UnverifiedAccountCleanup(userRepository, emailVerificationRepository, resetPasswordRepository,
                Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE));
    }

    @Test
    void removesAccountsWhoseLastEmailIsSevenDaysOldOrOlder() {
        User alice = user(1L, "alice@test.com");
        User bob = user(2L, "bob@test.com");
        when(userRepository.findUnverifiedWithoutEmailSince(SEVEN_DAYS_AGO)).thenReturn(List.of(alice, bob));
        when(userRepository.deleteUnverifiedWithoutLink(List.of(1L, 2L))).thenReturn(2);

        assertThat(cleanup.removeUnverifiedAccounts()).isEqualTo(2);

        // Links first (the user rows are referenced by them), then the users, then their reset links.
        InOrder inOrder = inOrder(emailVerificationRepository, userRepository, resetPasswordRepository);
        inOrder.verify(emailVerificationRepository).deleteOfUsersSentUntil(List.of(1L, 2L), SEVEN_DAYS_AGO);
        inOrder.verify(userRepository).deleteUnverifiedWithoutLink(List.of(1L, 2L));
        inOrder.verify(resetPasswordRepository).deleteOrphanedLinksOf(List.of("alice@test.com", "bob@test.com"));
    }

    @Test
    void doesNothingWhenNoAccountQualifies() {
        when(userRepository.findUnverifiedWithoutEmailSince(SEVEN_DAYS_AGO)).thenReturn(List.of());

        assertThat(cleanup.removeUnverifiedAccounts()).isZero();

        verifyNoInteractions(emailVerificationRepository, resetPasswordRepository);
        verify(userRepository, never()).deleteUnverifiedWithoutLink(any());
    }

    private static User user(Long id, String email) {
        User user = new User("Test", "User", email, "hash", "address");
        user.setId(id);
        return user;
    }
}
