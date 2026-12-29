package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.mail.PasswordResetRequested;
import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.ResetPasswordRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ResetPasswordServiceTest {

    private static final String EMAIL = "alice@test.com";
    private static final String KEY = "some-key";
    // A zone far from UTC: expiry must not depend on where the app or the database runs.
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    private static final LocalDateTime NOW = LocalDateTime.of(2030, 1, 1, 12, 0);

    @Mock private ResetPasswordRepository repository;
    @Mock private ApplicationEventPublisher events;
    private ResetPasswordService service;
    private User user;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        service = new ResetPasswordService(repository, events, clock, "https://app.example/reset?key={key}");
        user = new User("Alice", "T", EMAIL, "hash", "address");
        user.setId(7L);
    }

    @Test
    void aNewLinkReplacesThePreviousOneExpiresIn30MinutesAndGoesToTheMailer() {
        service.sendLink(user);

        String url = publishedLinks().getFirst();
        InOrder inOrder = inOrder(repository);
        inOrder.verify(repository).deleteByEmail(EMAIL);
        ArgumentCaptor<ResetPassword> saved = ArgumentCaptor.forClass(ResetPassword.class);
        inOrder.verify(repository).save(saved.capture());

        assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
        // The configured link, with the key in place of {key}.
        assertThat(url).startsWith("https://app.example/reset?key=");
        String key = url.substring(url.indexOf('=') + 1);
        // 32 random bytes, URL-safe Base64 without padding; only the hash is stored.
        assertThat(key).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(saved.getValue().getKeyHash()).isEqualTo(LinkKeys.hash(key)).doesNotContain(key);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plusMinutes(30));
    }

    @Test
    void eachLinkGetsADifferentKey() {
        service.sendLink(user);
        service.sendLink(user);

        assertThat(publishedLinks()).doesNotHaveDuplicates().hasSize(2);
    }

    @Test
    void aKeyIsFoundByItsHash() {
        givenLinkExpiringAt(NOW.plusMinutes(1));

        service.findLink(KEY);

        verify(repository).findByKeyHash(LinkKeys.hash(KEY));
        // SHA-256 in hex, and the same key always gives the same hash.
        assertThat(LinkKeys.hash(KEY)).hasSize(64).isEqualTo(LinkKeys.hash(KEY))
                .isNotEqualTo(LinkKeys.hash(KEY + "x"));
    }

    @Test
    void linkIsValidUntilItsExpiryTimeIncluded() {
        givenLinkExpiringAt(NOW.plusMinutes(1));
        assertThat(service.isLinkExpired(KEY)).isFalse();

        givenLinkExpiringAt(NOW);
        assertThat(service.isLinkExpired(KEY)).isFalse();
    }

    @Test
    void linkPastItsExpiryTimeIsExpired() {
        givenLinkExpiringAt(NOW.minusSeconds(1));

        assertThat(service.isLinkExpired(KEY)).isTrue();
    }

    @Test
    void unknownLinkCountsAsExpired() {
        when(repository.findByKeyHash(anyString())).thenReturn(Optional.empty());

        assertThat(service.isLinkExpired(KEY)).isTrue();
    }

    /** The links handed to the mailer (the email is sent once the link is committed); they are never logged. */
    private List<String> publishedLinks() {
        ArgumentCaptor<PasswordResetRequested> published = ArgumentCaptor.forClass(PasswordResetRequested.class);
        verify(events, atLeastOnce()).publishEvent(published.capture());
        assertThat(published.getAllValues()).allSatisfy(event -> {
            assertThat(event.userId()).isEqualTo(7L);
            assertThat(event.email()).isEqualTo(EMAIL);
        });
        return published.getAllValues().stream().map(PasswordResetRequested::link).toList();
    }

    private void givenLinkExpiringAt(LocalDateTime expiresAt) {
        when(repository.findByKeyHash(anyString()))
                .thenReturn(Optional.of(new ResetPassword(EMAIL, LinkKeys.hash(KEY), expiresAt)));
    }
}
