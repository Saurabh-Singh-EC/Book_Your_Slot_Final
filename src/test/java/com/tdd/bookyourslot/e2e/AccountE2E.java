package com.tdd.bookyourslot.e2e;

import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

/** Registration, login, profile, refresh tokens and password change. */
class AccountE2E extends E2ESupport {

    private static final String PROFILE = "/api/v1/booking/user/profile";
    private static final String REFRESH = "/api/v1/booking/refresh-token";
    private static final String CHANGE_PASSWORD = "/api/v1/booking/user/reset-password";

    @Test
    void registersAUserWithTheUserRoleAndNoPasswordInTheResponse() {
        String email = newEmail();

        register(email, PASSWORD).then().statusCode(201)
                .body("data.user.email", equalTo(email))
                .body("data.user.roleName", equalTo("USER"))
                .body("data.user.password", nullValue());
    }

    @Test
    void refusesASecondAccountWithTheSameEmail() {
        String email = newEmail();
        register(email, PASSWORD).then().statusCode(201);

        register(email, PASSWORD).then().statusCode(409)
                .body("reason", equalTo("Email already used. Please use a new email and try again."));
    }

    @Test
    void refusesAnInvalidEmail() {
        register("not-an-email", PASSWORD).then().statusCode(400)
                .body("reason", equalTo("Invalid email. Please enter a valid email address"));
    }

    @Test
    void answersAWrongPasswordAndAnUnknownEmailTheSameWay() {
        Account user = newUser();

        String wrongPassword = loginResponse(user.email(), "wrong-password").then().statusCode(400).extract().path("reason");
        String unknownEmail = loginResponse(newEmail(), PASSWORD).then().statusCode(400).extract().path("reason");

        assertThat(wrongPassword).isEqualTo(unknownEmail);
    }

    @Test
    void logsInWithAccessAndRefreshTokens() {
        String email = newEmail();
        register(email, PASSWORD).then().statusCode(201);

        loginResponse(email, PASSWORD).then().statusCode(200)
                .body("data.user.email", equalTo(email))
                .body("data.access_token", notNullValue())
                .body("data.refresh_token", notNullValue());
    }

    @Test
    void showsTheProfileOfTheLoggedInUser() {
        Account user = newUser();

        as(user.accessToken()).get(PROFILE).then().statusCode(200)
                .body("data.user.email", equalTo(user.email()));
    }

    @Test
    void exchangesARefreshTokenForAWorkingAccessToken() {
        Account user = newUser();

        String newAccessToken = anonymous().body(Map.of("refresh_token", user.refreshToken())).post(REFRESH)
                .then().statusCode(200).extract().path("data.access_token");

        as(newAccessToken).get(PROFILE).then().statusCode(200).body("data.user.email", equalTo(user.email()));
    }

    @Test
    void refusesAnAccessTokenAsARefreshToken() {
        Account user = newUser();

        anonymous().body(Map.of("refresh_token", user.accessToken())).post(REFRESH).then().statusCode(401);
    }

    @Test
    void refusesARefreshTokenAsAnAccessToken() {
        Account user = newUser();

        as(user.refreshToken()).get(PROFILE).then().statusCode(401);
    }

    @Test
    void changingThePasswordSignsOutEverywhere() {
        Account user = newUser();
        String newPassword = "E2e-new-password2";

        as(user.accessToken()).body(Map.of("oldPassword", PASSWORD, "newPassword", newPassword,
                        "confirmNewPassword", newPassword))
                .post(CHANGE_PASSWORD).then().statusCode(200);

        as(user.accessToken()).get(PROFILE).then().statusCode(401);
        anonymous().body(Map.of("refresh_token", user.refreshToken())).post(REFRESH).then().statusCode(401);
        loginResponse(user.email(), PASSWORD).then().statusCode(400);
        JsonPath relogin = loginResponse(user.email(), newPassword).then().statusCode(200).extract().jsonPath();
        as(relogin.getString("data.access_token")).get(PROFILE).then().statusCode(200);
    }

    @Test
    void refusesAPasswordChangeWithAWrongOldPassword() {
        Account user = newUser();

        as(user.accessToken()).body(Map.of("oldPassword", "wrong", "newPassword", "Another-1", "confirmNewPassword", "Another-1"))
                .post(CHANGE_PASSWORD).then().statusCode(400)
                .body("reason", equalTo("The old password is incorrect. Please try again."));
    }

    @Test
    void refusesAPasswordChangeWhenTheConfirmationDiffers() {
        Account user = newUser();

        as(user.accessToken()).body(Map.of("oldPassword", PASSWORD, "newPassword", "Another-1", "confirmNewPassword", "Another-2"))
                .post(CHANGE_PASSWORD).then().statusCode(400)
                .body("reason", equalTo("The new password and confirmation password do not match. Please try again."));
    }
}
