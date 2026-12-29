package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.mail.EmailVerificationRequested;
import com.tdd.bookyourslot.model.EmailVerification;
import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.EmailVerificationRepository;
import com.tdd.bookyourslot.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailVerificationServiceTest {

    private static final String KEY = "some-key";
    // A zone far from UTC: the time rules must not depend on where the app or the database runs.
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 1, 12, 0);

    @Mock private EmailVerificationRepository repository;
    @Mock private UserRepository userRepository;
    @Mock private ApplicationEventPublisher events;
    private EmailVerificationService service;
    private User user;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        service = new EmailVerificationService(repository, userRepository, events, clock,
                "https://app.example/verify-email?key={key}");
        user = new User("Alice", "T", "alice@test.com", "hash", "address");
        user.setId(7L);
    }

    @Test
    void theFirstLinkIsValid24HoursAndOnlyItsHashIsStored() {
        service.sendFirstLink(user);

        ArgumentCaptor<EmailVerification> saved = ArgumentCaptor.forClass(EmailVerification.class);
        verify(repository).save(saved.capture());
        String link = publishedLink();
        assertThat(link).startsWith("https://app.example/verify-email?key=");
        String key = link.substring(link.indexOf('=') + 1);
        assertThat(saved.getValue().getUser()).isSameAs(user);
        assertThat(saved.getValue().getKeyHash()).isEqualTo(LinkKeys.hash(key)).doesNotContain(key);
        assertThat(saved.getValue().getCreatedAt()).isEqualTo(NOW);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plusHours(24));
    }

    @Test
    void aResendReplacesOnlyALinkCreatedAtLeastTwoMinutesAgo() {
        when(repository.replaceIfCreatedUntil(eq(7L), anyString(), any(), any(), any())).thenReturn(1);

        service.resendLink(user);

        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        // The database replaces the link only if created_at <= this: exactly 2 minutes ago still counts.
        verify(repository).replaceIfCreatedUntil(eq(7L), hash.capture(), eq(NOW), eq(NOW.plusHours(24)), eq(NOW.minusMinutes(2)));
        String link = publishedLink();
        assertThat(hash.getValue()).isEqualTo(LinkKeys.hash(link.substring(link.indexOf('=') + 1)));
    }

    @Test
    void aResendWithinTwoMinutesSendsNothing() {
        when(repository.replaceIfCreatedUntil(eq(7L), anyString(), any(), any(), any())).thenReturn(0);
        when(repository.existsByUserId(7L)).thenReturn(true);

        service.resendLink(user);

        verify(repository, never()).save(any());
        verifyNoInteractions(events);
    }

    @Test
    void aResendForAnAccountWithoutALinkCreatesOne() {
        when(repository.replaceIfCreatedUntil(eq(7L), anyString(), any(), any(), any())).thenReturn(0);
        when(repository.existsByUserId(7L)).thenReturn(false);

        service.resendLink(user);

        verify(repository).save(any(EmailVerification.class));
        verify(events).publishEvent(any(EmailVerificationRequested.class));
    }

    @Test
    void aVerifiedAccountGetsNoNewLink() {
        user.setEmailVerifiedAt(NOW.minusDays(1));

        service.resendLink(user);

        verifyNoInteractions(repository, events);
    }

    @Test
    void aLinkIsStillValidAtItsExactExpiryTime() {
        givenLinkExpiringAt(NOW);

        service.confirm(KEY);

        assertThat(user.getEmailVerifiedAt()).isEqualTo(NOW);
        verify(userRepository).save(user);
        verify(repository).deleteByUserId(7L);
    }

    @Test
    void aLinkPastItsExpiryTimeIsRefused() {
        givenLinkExpiringAt(NOW.minusNanos(1_000));

        assertThatThrownBy(() -> service.confirm(KEY)).isInstanceOf(ApiException.class)
                .hasMessage(EmailVerificationService.INVALID_LINK_MESSAGE);
        assertThat(user.isEmailVerified()).isFalse();
    }

    @Test
    void anUnknownLinkIsRefused() {
        when(repository.findByKeyHash(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.confirm(KEY)).isInstanceOf(ApiException.class)
                .hasMessage(EmailVerificationService.INVALID_LINK_MESSAGE);
    }

    @Test
    void verifyingAgainKeepsTheFirstTimeButStillRemovesLinks() {
        user.setEmailVerifiedAt(NOW.minusDays(3));

        service.markVerified(user);

        assertThat(user.getEmailVerifiedAt()).isEqualTo(NOW.minusDays(3));
        verify(userRepository, never()).save(any());
        verify(repository).deleteByUserId(7L);
    }

    private void givenLinkExpiringAt(LocalDateTime expiresAt) {
        when(repository.findByKeyHash(LinkKeys.hash(KEY)))
                .thenReturn(Optional.of(new EmailVerification(user, LinkKeys.hash(KEY), NOW.minusHours(24), expiresAt)));
    }

    private String publishedLink() {
        ArgumentCaptor<EmailVerificationRequested> event = ArgumentCaptor.forClass(EmailVerificationRequested.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue().userId()).isEqualTo(7L);
        assertThat(event.getValue().email()).isEqualTo("alice@test.com");
        return event.getValue().link();
    }
}
