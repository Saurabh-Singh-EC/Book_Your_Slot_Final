package com.codeWithSrb.bookyourslot.provider;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.InvalidClaimException;
import com.auth0.jwt.exceptions.SignatureVerificationException;
import com.codeWithSrb.bookyourslot.config.UserDetailsImpl;
import com.codeWithSrb.bookyourslot.model.Role;
import com.codeWithSrb.bookyourslot.model.UserInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.GrantedAuthority;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
        String token = tokenProvider.createAccessToken(userDetails());
        MockHttpServletRequest request = new MockHttpServletRequest();

        assertThat(tokenProvider.getSubject(token, request)).isEqualTo("alice@test.com");
        assertThat(tokenProvider.isSubjectAndTokenValid("alice@test.com", token, request)).isTrue();
        assertThat(tokenProvider.getGrantedAuthorities(token))
                .extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("USER:READ", "USER:WRITE", "ROLE_USER");
    }

    @Test
    void refreshTokenHasNoAuthoritiesSoItCannotBeUsedAsAnAccessToken() {
        String refreshToken = tokenProvider.createRefreshToken(userDetails());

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

        assertThatThrownBy(() -> tokenProvider.getSubject(forged, new MockHttpServletRequest()))
                .isInstanceOf(SignatureVerificationException.class);
    }

    private static UserDetailsImpl userDetails() {
        UserInfo user = new UserInfo("Alice", "T", "alice@test.com", "hash", "address");
        return new UserDetailsImpl(user, new Role("USER", "USER:READ,USER:WRITE"));
    }
}
