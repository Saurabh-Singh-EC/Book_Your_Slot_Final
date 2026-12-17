package com.tdd.bookyourslot.e2e;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.hamcrest.Matchers.equalTo;

/** Who may call what: public routes, missing or bad tokens, permissions, unknown routes. */
class AccessE2E extends E2ESupport {

    @Test
    void browsingNeedsNoToken() {
        anonymous().get("/api/v1/movies").then().statusCode(200);
    }

    @Test
    void aMissingTokenGets401WithTheBearerChallenge() {
        anonymous().get("/api/v1/booking").then().statusCode(401)
                .header("WWW-Authenticate", "Bearer")
                .body("statusCode", equalTo(401));
    }

    @Test
    void aMalformedTokenGets401() {
        as("not-a-token").get("/api/v1/booking").then().statusCode(401);
    }

    @Test
    void aTokenWithAForgedSignatureGets401() {
        String token = newUser().accessToken();
        String forged = token.substring(0, token.lastIndexOf('.') + 1) + "Zm9yZ2Vk";

        as(forged).get("/api/v1/booking").then().statusCode(401);
    }

    @Test
    void aUserCannotUseAdminRoutes() {
        String token = newUser().accessToken();

        as(token).get("/api/v1/admin/screens").then().statusCode(403)
                .body("reason", equalTo("You don't have enough permission."));
        as(token).body(Map.of("title", unique("Not allowed"), "durationMinutes", 90))
                .post("/api/v1/admin/movies").then().statusCode(403);
    }

    @Test
    void anAdminCanUseAdminRoutes() {
        asAdmin().get("/api/v1/admin/screens").then().statusCode(200);
    }

    @Test
    void anUnknownRouteGetsAJson404() {
        as(newUser().accessToken()).get("/api/v1/no-such-route").then().statusCode(404)
                .body("statusCode", equalTo(404))
                .body("reason", equalTo("The requested resource was not found."));
    }
}
