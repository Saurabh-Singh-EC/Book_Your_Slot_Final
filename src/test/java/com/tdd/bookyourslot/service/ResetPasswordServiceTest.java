package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.repository.ResetPasswordRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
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
    private ResetPasswordService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW.atZone(ZONE).toInstant(), ZONE);
        service = new ResetPasswordService(repository, clock);
        // The link is built from the current request.
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void createReplacesThePreviousLinkAndExpiresIn30Minutes() {
        String url = service.createResetLink(EMAIL);

        InOrder inOrder = inOrder(repository);
        inOrder.verify(repository).deleteByEmail(EMAIL);
        ArgumentCaptor<ResetPassword> saved = ArgumentCaptor.forClass(ResetPassword.class);
        inOrder.verify(repository).save(saved.capture());

        assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
        assertThat(url).contains("/api/v1/auth/password-reset/");
        String key = url.substring(url.lastIndexOf('/') + 1);
        // 32 random bytes, URL-safe Base64 without padding; only the hash is stored.
        assertThat(key).hasSize(43).matches("[A-Za-z0-9_-]+");
        assertThat(saved.getValue().getKeyHash()).isEqualTo(ResetPasswordService.hash(key)).doesNotContain(key);
        assertThat(saved.getValue().getExpiresAt()).isEqualTo(NOW.plusMinutes(30));
    }

    @Test
    void eachLinkGetsADifferentKey() {
        assertThat(service.createResetLink(EMAIL)).isNotEqualTo(service.createResetLink(EMAIL));
    }

    @Test
    void aKeyIsFoundByItsHash() {
        givenLinkExpiringAt(NOW.plusMinutes(1));

        service.findLink(KEY);

        verify(repository).findByKeyHash(ResetPasswordService.hash(KEY));
        // SHA-256 in hex, and the same key always gives the same hash.
        assertThat(ResetPasswordService.hash(KEY)).hasSize(64).isEqualTo(ResetPasswordService.hash(KEY))
                .isNotEqualTo(ResetPasswordService.hash(KEY + "x"));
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

    private void givenLinkExpiringAt(LocalDateTime expiresAt) {
        when(repository.findByKeyHash(anyString()))
                .thenReturn(Optional.of(new ResetPassword(EMAIL, ResetPasswordService.hash(KEY), expiresAt)));
    }
}
