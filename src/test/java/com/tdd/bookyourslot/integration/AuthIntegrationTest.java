package com.tdd.bookyourslot.integration;

import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import static com.tdd.bookyourslot.security.TokenProvider.AUDIENCE;
import static com.tdd.bookyourslot.security.TokenProvider.ISSUER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthIntegrationTest extends AbstractIntegrationTest {

    @Value("${jwt.secret}")
    private String jwtSecret;

    @Test
    void registeredUserCanLogInAndSeeTheirProfile() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);

        ApiResponse profile = getAs(token, "/users/me").assertStatus(200);

        assertThat(profile.json().at("/email").asString()).isEqualTo(email);
        assertThat(profile.json().at("/roleName").asString()).isEqualTo("USER");
    }

    @Test
    void theUserInResponsesHasItsRoleButNotTheInternalPermissions() throws Exception {
        String email = uniqueEmail();
        ApiResponse registered = registerVerified(email);
        ApiResponse login = login(email, PASSWORD).assertStatus(200);
        ApiResponse profile = getAs(login.json().at("/access_token").asString(), "/users/me").assertStatus(200);

        // Permissions stay in the token and on the server; a client only needs the role.
        for (JsonNode user : List.of(registered.json(), login.json().get("user"), profile.json())) {
            assertThat(user.propertyNames())
                    .containsExactlyInAnyOrder("id", "firstName", "lastName", "email", "address", "roleName");
        }
    }

    @Test
    void loginReturnsAccessAndRefreshTokens() throws Exception {
        String email = uniqueEmail();
        registerVerified(email);

        ApiResponse login = login(email, PASSWORD).assertStatus(200);

        assertThat(login.json().at("/access_token").asString()).isNotBlank();
        assertThat(login.json().at("/refresh_token").asString()).isNotBlank();
    }

    @Test
    void registeringTheSameEmailTwiceIsAConflict() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);

        ApiResponse second = register(email).assertStatus(409);

        assertThat(second.text()).contains("Email already used");
    }

    @Test
    void registrationValidatesTheBody() throws Exception {
        ApiResponse response = postPublic("/auth/register", Map.of(
                "firstName", "", "lastName", "User", "email", "not-an-email", "password", "x", "address", "x")).assertStatus(400);

        assertThat(response.text()).contains("First name cannot be empty").contains("Invalid email");
    }

    @Test
    void registrationRefusesNamesAndAddressesOfOnlySpaces() throws Exception {
        ApiResponse response = postPublic("/auth/register", Map.of("firstName", "   ", "lastName", " ", "email", uniqueEmail(),
                "password", PASSWORD, "address", "\t")).assertStatus(400);

        assertThat(response.json().at("/errors").findValuesAsString("field"))
                .containsExactlyInAnyOrder("firstName", "lastName", "address");
    }

    @Test
    void registrationRefusesFieldsLongerThanTheirColumns() throws Exception {
        String label = "a".repeat(63);
        // A valid address (64-character local part, 63-character domain labels) that is still too long for the column.
        String longEmail = "b".repeat(64) + "@" + label + "." + label + "." + label + ".com";
        Map<String, String> registration = Map.of("firstName", "x".repeat(256), "lastName", "x".repeat(256),
                "email", longEmail, "password", PASSWORD, "address", "x".repeat(256));

        ApiResponse response = postPublic("/auth/register", registration).assertStatus(400);

        assertThat(response.json().at("/errors").findValuesAsString("field"))
                .containsExactlyInAnyOrder("firstName", "lastName", "email", "address");
    }

    @Test
    void registerAnswers201WithTheNewUserAndNoPassword() throws Exception {
        String email = uniqueEmail();

        ApiResponse response = register(email).assertStatus(201);

        assertThat(response.json().at("/email").asString()).isEqualTo(email);
        assertThat(response.json().has("password")).isFalse();
    }

    @Test
    void sameEmailRegisteredAtTheSameMomentHasOneWinnerAndNoServerError() throws Exception {
        String email = uniqueEmail();
        int attempts = 10;
        List<Callable<ApiResponse>> requests = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            requests.add(() -> register(email));
        }

        List<ApiResponse> responses = runAtTheSameTime(requests);

        assertThat(responses).filteredOn(r -> r.status() == 201).hasSize(1);
        assertThat(responses).filteredOn(r -> r.status() != 201).hasSize(attempts - 1)
                .allSatisfy(r -> {
                    assertThat(r.status()).isEqualTo(409);
                    assertThat(r.text()).contains("Email already used");
                });
        assertThat(jdbcTemplate.queryForObject("select count(*) from user_info where email = ?", Long.class, email)).isEqualTo(1);
    }

    /** Each registration also replaces the user's verification link: that must not lock other users out. */
    @Test
    void differentPeopleRegisteringAtTheSameMomentAllGetTheirAccount() throws Exception {
        List<Callable<ApiResponse>> requests = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String email = uniqueEmail();
            requests.add(() -> register(email));
        }

        assertThat(runAtTheSameTime(requests)).extracting(ApiResponse::status).containsOnly(201);
    }

    @Test
    void wrongPasswordAndUnknownEmailGetTheSameAnswer() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);

        ApiResponse wrongPassword = login(email, "WrongPassword1!").assertStatus(400);
        ApiResponse unknownEmail = login(uniqueEmail(), PASSWORD).assertStatus(400);

        assertThat(wrongPassword.text()).isEqualTo("Incorrect email or password.");
        assertThat(unknownEmail.text()).isEqualTo("Incorrect email or password.");
    }

    @Nested
    class RejectedTokensGet401 {

        // One message for every invalid token: the JWT library's reason (format, signature, expiry) stays in the log.
        private static final String INVALID_TOKEN = "Your session has expired or is not valid. Please log in again.";

        @Test
        void missingToken() throws Exception {
            ApiResponse response = getAs(null, "/users/me").assertStatus(401);

            assertThat(response.text()).contains("Invalid or missing authorization token");
        }

        @Test
        void headerWithoutBearerPrefix() throws Exception {
            String token = registerAndLogin(uniqueEmail());

            call(get(BASE + "/users/me").header("Authorization", token)).assertStatus(401);
        }

        @Test
        void malformedToken() throws Exception {
            assertThat(getAs("not-a-jwt", "/users/me").assertStatus(401).text()).isEqualTo(INVALID_TOKEN);
        }

        @Test
        void tokenSignedWithAnotherSecret() throws Exception {
            String email = uniqueEmail();
            register(email).assertStatus(201);
            // Signed with the literal value the app used by mistake before the @Value fix.
            String forged = accessToken(email, Instant.now().plusSeconds(600), "&{jwt.secret}");

            assertThat(getAs(forged, "/users/me").assertStatus(401).text()).isEqualTo(INVALID_TOKEN);
        }

        @Test
        void expiredToken() throws Exception {
            String email = uniqueEmail();
            register(email).assertStatus(201);

            assertThat(getAs(accessToken(email, Instant.now().minusSeconds(60), jwtSecret), "/users/me").assertStatus(401).text())
                    .isEqualTo(INVALID_TOKEN);
        }

        @Test
        void refreshTokenUsedAsAccessToken() throws Exception {
            String email = uniqueEmail();
            register(email).assertStatus(201);
            String refreshToken = login(email, PASSWORD).json().at("/refresh_token").asString();

            assertThat(getAs(refreshToken, "/users/me").assertStatus(401).text()).isEqualTo(INVALID_TOKEN);
        }

        @Test
        void validTokenForAUserThatDoesNotExist() throws Exception {
            assertThat(getAs(accessToken(uniqueEmail(), Instant.now().plusSeconds(600), jwtSecret), "/users/me").assertStatus(401).text())
                    .isEqualTo(INVALID_TOKEN);
        }

        @Test
        void responseTellsTheClientToUseBearerAuth() throws Exception {
            mockMvc.perform(get(BASE + "/users/me"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string("WWW-Authenticate", "Bearer"));
        }

        private String accessToken(String email, Instant expiresAt, String secret) {
            return JWT.create()
                    .withIssuer(ISSUER).withAudience(AUDIENCE)
                    .withSubject(email)
                    .withArrayClaim("authorities", new String[]{"USER:READ"})
                    .withExpiresAt(expiresAt)
                    .sign(Algorithm.HMAC512(secret));
        }
    }

    @Test
    void passwordResetRoutesArePublic() throws Exception {
        // Reaching the service (400 "Unable to reset password") proves security let the request through without a token.
        ApiResponse response = postPublic("/auth/password-reset/confirm",
                Map.of("key", "unknown-key", "newPassword", "New-password-1!", "confirmNewPassword", "New-password-1!")).assertStatus(400);
        assertThat(response.text()).contains("Unable to reset password");

        postPublic("/auth/password-reset", Map.of("email", uniqueEmail())).assertStatus(202);
    }
}
