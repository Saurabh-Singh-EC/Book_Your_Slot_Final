package com.tdd.bookyourslot.integration;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;

import java.util.Date;
import java.util.Map;

import static com.tdd.bookyourslot.security.TokenProvider.AUDIENCE;
import static com.tdd.bookyourslot.security.TokenProvider.ISSUER;
import static org.assertj.core.api.Assertions.assertThat;

/** Getting a new access token with the refresh token from login. */
class RefreshTokenIntegrationTest extends AbstractIntegrationTest {

    private static final String INVALID_MESSAGE = "Your session has expired or is not valid. Please log in again.";

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Test
    void refreshTokenGivesAWorkingAccessTokenWithoutAnAccessToken() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String refreshToken = login(email, PASSWORD).assertStatus(200).json().at("/data/refresh_token").asString();

        ApiResponse refreshed = refresh(refreshToken).assertStatus(200);
        String accessToken = refreshed.json().at("/data/access_token").asString();

        assertThat(refreshed.json().at("/data/refresh_token").isMissingNode()).isTrue();
        assertThat(getAs(accessToken, "/user/profile").assertStatus(200).json().at("/data/user/email").asString()).isEqualTo(email);
        // The refresh token is not used up: it works until it expires.
        refresh(refreshToken).assertStatus(200);
    }

    @Test
    void newAccessTokenCarriesTheUsersCurrentRole() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        String refreshToken = login(email, PASSWORD).assertStatus(200).json().at("/data/refresh_token").asString();
        makeAdmin(email);

        String accessToken = refresh(refreshToken).assertStatus(200).json().at("/data/access_token").asString();

        assertThat(JWT.decode(accessToken).getClaim("authorities").asList(String.class)).contains("ROLE_ADMIN");
    }

    @Test
    void accessTokenCannotBeExchangedAndRefreshTokenCannotBeUsedAsAnAccessToken() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        ApiResponse login = login(email, PASSWORD).assertStatus(200);
        String accessToken = login.json().at("/data/access_token").asString();
        String refreshToken = login.json().at("/data/refresh_token").asString();

        assertThat(refresh(accessToken).assertStatus(401).text()).isEqualTo(INVALID_MESSAGE);
        getAs(refreshToken, "/user/profile").assertStatus(401);
    }

    @Test
    void refreshTokenStopsWorkingAfterAPasswordChange() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        ApiResponse login = login(email, PASSWORD).assertStatus(200);
        String refreshToken = login.json().at("/data/refresh_token").asString();

        postAs(login.json().at("/data/access_token").asString(), "/user/reset-password",
                Map.of("oldPassword", PASSWORD, "newPassword", "N3w!password", "confirmNewPassword", "N3w!password"))
                .assertStatus(200);

        assertThat(refresh(refreshToken).assertStatus(401).text()).isEqualTo("Your password was changed. Please log in again.");
    }

    @Test
    void expiredUnknownUserOrGarbageTokensAre401AndAMissingTokenIs400() throws Exception {
        String expired = JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE).withSubject(uniqueEmail())
                .withClaim("token_use", "refresh").withExpiresAt(new Date(System.currentTimeMillis() - 1000))
                .sign(Algorithm.HMAC512(jwtSecret));
        String unknownUser = JWT.create().withIssuer(ISSUER).withAudience(AUDIENCE).withSubject(uniqueEmail())
                .withClaim("token_use", "refresh").withExpiresAt(new Date(System.currentTimeMillis() + 60_000))
                .sign(Algorithm.HMAC512(jwtSecret));

        for (String token : new String[]{expired, unknownUser, "not-a-jwt"}) {
            ApiResponse response = refresh(token).assertStatus(401);
            assertThat(response.text()).isEqualTo(INVALID_MESSAGE);
            assertThat(response.json().toString()).doesNotContain("Exception", "java.", "does not exist");
        }
        assertThat(postPublic("/refresh-token", Map.of()).assertStatus(400).text()).isEqualTo("Refresh token is required");
    }

    private ApiResponse refresh(String refreshToken) throws Exception {
        return postPublic("/refresh-token", Map.of("refresh_token", refreshToken));
    }
}
