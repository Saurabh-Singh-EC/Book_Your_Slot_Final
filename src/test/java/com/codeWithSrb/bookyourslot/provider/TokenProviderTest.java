package com.codeWithSrb.bookyourslot.provider;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.auth0.jwt.exceptions.InvalidClaimException;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.codeWithSrb.bookyourslot.config.UserDetailsImpl;
import com.codeWithSrb.bookyourslot.model.Role;
import com.codeWithSrb.bookyourslot.model.UserInfo;
import com.codeWithSrb.bookyourslot.service.UserDetailsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.core.GrantedAuthority;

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
                .withIssuer("CODE_WITH_SRB_LLC")
                .withSubject("alice@test.com")
                .withArrayClaim("authorities", new String[]{"ADMIN:DELETE"})
                .sign(Algorithm.HMAC512("&{jwt.secret}"));

        assertThatThrownBy(() -> tokenProvider.verify(forged))
                .isInstanceOf(SignatureVerificationException.class);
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
            String legacy = JWT.create().withIssuer("CODE_WITH_SRB_LLC").withSubject("alice@test.com")
                    .withArrayClaim("authorities", new String[]{"USER:READ"}).sign(Algorithm.HMAC512(SECRET));

            assertThat(provider.getAuthentication(provider.verify(legacy), new MockHttpServletRequest())).isNotNull();
            alice.setTokenVersion(1);
            assertThatThrownBy(() -> provider.getAuthentication(provider.verify(legacy), new MockHttpServletRequest()))
                    .isInstanceOf(CredentialsExpiredException.class);
        }
    }

    private static UserDetailsImpl userDetails() {
        UserInfo user = new UserInfo("Alice", "T", "alice@test.com", "hash", "address");
        return new UserDetailsImpl(user, new Role("USER", "USER:READ,USER:WRITE"));
    }
}
