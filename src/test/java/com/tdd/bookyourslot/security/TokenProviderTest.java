package com.tdd.bookyourslot.security;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.exceptions.InvalidClaimException;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.Role;
import com.tdd.bookyourslot.model.UserInfo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Date;

import static com.tdd.bookyourslot.security.TokenProvider.AUDIENCE;
import static com.tdd.bookyourslot.security.TokenProvider.ISSUER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TokenProviderTest {

    private static final String SECRET = "s".repeat(64);

    private final TokenProvider tokenProvider = new TokenProvider(null, SECRET);

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   "})
    void rejectsMissingSecret(String secret) {
        assertThatThrownBy(() -> new TokenProvider(null, secret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("jwt.secret is not set");
    }

    @Test
    void rejectsSecretShorterThan64Bytes() {
        assertThatThrownBy(() -> new TokenProvider(null, "s".repeat(63)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 64 bytes");
    }

    @Test
    void accessTokenCarriesSubjectAndAuthorities() {
        DecodedJWT token = tokenProvider.verify(tokenProvider.createAccessToken(userDetails()));

        assertThat(token.getSubject()).isEqualTo("alice@test.com");
        assertThat(tokenProvider.getGrantedAuthorities(token))
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("USER:READ", "USER:WRITE", "ROLE_USER");
    }

    @Test
    void refreshTokenHasNoAuthoritiesSoItCannotBeUsedAsAnAccessToken() {
        DecodedJWT refreshToken = tokenProvider.verify(tokenProvider.createRefreshToken(userDetails()));

        assertThatThrownBy(() -> tokenProvider.getGrantedAuthorities(refreshToken))
                .isInstanceOf(InvalidClaimException.class)
                .hasMessageContaining("Use an access token");
    }

    @Test
    void rejectsTokenSignedWithAnotherSecret() {
        // The secret that was used by mistake before the @Value typo was fixed.
        String forged = JWT.create()
                .withIssuer(ISSUER).withAudience(AUDIENCE)
                .withSubject("alice@test.com")
                .withArrayClaim("authorities", new String[]{"ADMIN:DELETE"})
                .sign(Algorithm.HMAC512("&{jwt.secret}"));

        assertThatThrownBy(() -> tokenProvider.verify(forged))
                .isInstanceOf(SignatureVerificationException.class);
    }

    @Test
    void rejectsTokenMeantForAnotherAudience() {
        String forAnotherService = JWT.create()
                .withIssuer(ISSUER)
                .withAudience("another-service")
                .withSubject("alice@test.com")
                .withArrayClaim("authorities", new String[]{"USER:READ"})
                .sign(Algorithm.HMAC512(SECRET));

        assertThatThrownBy(() -> tokenProvider.verify(forAnotherService))
                .isInstanceOf(InvalidClaimException.class)
                .hasMessageContaining("aud");
    }

    @Test
    void rejectsTokenFromAnotherIssuer() {
        // Also covers tokens issued under the app's previous issuer name: their users log in again once.
        String otherIssuer = JWT.create()
                .withIssuer("another-issuer")
                .withAudience(AUDIENCE)
                .withSubject("alice@test.com")
                .withArrayClaim("authorities", new String[]{"USER:READ"})
                .sign(Algorithm.HMAC512(SECRET));

        assertThatThrownBy(() -> tokenProvider.verify(otherIssuer))
                .isInstanceOf(InvalidClaimException.class)
                .hasMessageContaining("iss");
    }

    @Nested
    class TokenVersion {

        private final UserInfo alice = new UserInfo("Alice", "T", "alice@test.com", "hash", "address");
        private final UserDetailsServiceImpl users = mock(UserDetailsServiceImpl.class);
        private final TokenProvider provider = new TokenProvider(users, SECRET);

        @BeforeEach
        void aliceExists() {
            when(users.loadUserByUsername("alice@test.com")).thenReturn(new UserDetailsImpl(alice, new Role("USER", "USER:READ")));
        }

        @Test
        void tokenIssuedWithTheCurrentVersionIsAccepted() {
            DecodedJWT token = provider.verify(provider.createAccessToken(new UserDetailsImpl(alice, new Role("USER", "USER:READ"))));

            assertThat(provider.getAuthentication(token, new MockHttpServletRequest()).getName()).isEqualTo("alice@test.com");
        }

        @Test
        void tokenIssuedBeforeAPasswordChangeIsRefused() {
            DecodedJWT token = provider.verify(provider.createAccessToken(new UserDetailsImpl(alice, new Role("USER", "USER:READ"))));
            alice.setTokenVersion(alice.getTokenVersion() + 1); // the password changed

            assertThatThrownBy(() -> provider.getAuthentication(token, new MockHttpServletRequest()))
                    .isInstanceOf(CredentialsExpiredException.class)
                    .hasMessage("Your password was changed. Please log in again.");
        }

        @Test
        void tokenFromBeforeTokenVersionsCountsAsVersionZero() {
            String legacy = JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE).withSubject("alice@test.com")
                    .withArrayClaim("authorities", new String[]{"USER:READ"}).sign(Algorithm.HMAC512(SECRET));

            assertThat(provider.getAuthentication(provider.verify(legacy), new MockHttpServletRequest())).isNotNull();
            alice.setTokenVersion(1);
            assertThatThrownBy(() -> provider.getAuthentication(provider.verify(legacy), new MockHttpServletRequest()))
                    .isInstanceOf(CredentialsExpiredException.class);
        }
    }

    @Nested
    class RefreshToken {

        private final UserInfo alice = new UserInfo("Alice", "T", "alice@test.com", "hash", "address");
        private final UserDetailsImpl aliceDetails = new UserDetailsImpl(alice, new Role("USER", "USER:READ"));
        private final UserDetailsServiceImpl users = mock(UserDetailsServiceImpl.class);
        private final TokenProvider provider = new TokenProvider(users, SECRET);

        @BeforeEach
        void aliceExists() {
            when(users.loadUserByUsername("alice@test.com")).thenReturn(aliceDetails);
        }

        @Test
        void validRefreshTokenGivesTheCurrentUser() {
            assertThat(provider.verifyRefreshToken(provider.createRefreshToken(aliceDetails))).isSameAs(aliceDetails);
        }

        @Test
        void accessTokenCannotBeUsedAsARefreshToken() {
            assertUnauthorized(provider.createAccessToken(aliceDetails), "Your session has expired or is not valid. Please log in again.");
        }

        @Test
        void refreshTokenIssuedBeforeAPasswordChangeIsRefused() {
            String token = provider.createRefreshToken(aliceDetails);
            alice.setTokenVersion(alice.getTokenVersion() + 1);

            assertUnauthorized(token, "Your password was changed. Please log in again.");
        }

        @Test
        void refreshTokenOfADeletedUserIsRefused() {
            String token = provider.createRefreshToken(aliceDetails);
            when(users.loadUserByUsername("alice@test.com")).thenThrow(new UsernameNotFoundException("gone"));

            assertUnauthorized(token, "Your session has expired or is not valid. Please log in again.");
        }

        @Test
        void expiredForgedMalformedOrUnmarkedTokensAreRefused() {
            String expired = JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE).withSubject("alice@test.com")
                    .withClaim("token_use", "refresh").withExpiresAt(new Date(System.currentTimeMillis() - 1000))
                    .sign(Algorithm.HMAC512(SECRET));
            String forged = JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE).withSubject("alice@test.com")
                    .withClaim("token_use", "refresh").sign(Algorithm.HMAC512("x".repeat(64)));
            // Refresh tokens issued before this endpoint existed carry no "token_use": log in again once.
            String unmarked = JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE).withSubject("alice@test.com")
                    .sign(Algorithm.HMAC512(SECRET));

            for (String token : new String[]{expired, forged, "not-a-jwt", unmarked}) {
                assertUnauthorized(token, "Your session has expired or is not valid. Please log in again.");
            }
        }

        private void assertUnauthorized(String token, String message) {
            assertThatThrownBy(() -> provider.verifyRefreshToken(token))
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED))
                    .hasMessage(message);
        }
    }

    private static UserDetailsImpl userDetails() {
        UserInfo user = new UserInfo("Alice", "T", "alice@test.com", "hash", "address");
        return new UserDetailsImpl(user, new Role("USER", "USER:READ,USER:WRITE"));
    }
}
