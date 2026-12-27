package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

class ProfileIntegrationTest extends AbstractIntegrationTest {

    private static final Map<String, String> NEW_PROFILE =
            Map.of("firstName", "Alicia", "lastName", "Tan", "address", "2 New Street");

    @Test
    void aUserChangesTheirNameAndAddress() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);

        ApiResponse updated = updateProfile(token, NEW_PROFILE).assertStatus(200);

        assertThat(updated.json().at("/firstName").asString()).isEqualTo("Alicia");
        assertThat(updated.json().at("/lastName").asString()).isEqualTo("Tan");
        assertThat(updated.json().at("/address").asString()).isEqualTo("2 New Street");
        assertThat(updated.json().at("/email").asString()).isEqualTo(email);
        // Stored, and the token from before the change still works: editing the profile signs nobody out.
        assertThat(getAs(token, "/users/me").assertStatus(200).json()).isEqualTo(updated.json());
    }

    @Test
    void theEmailAndRoleCannotBeChangedThroughTheProfile() throws Exception {
        String email = uniqueEmail();
        String token = registerAndLogin(email);

        updateProfile(token, Map.of("firstName", "A", "lastName", "B", "address", "C",
                "email", uniqueEmail(), "roleName", "ADMIN")).assertStatus(200);

        ApiResponse profile = getAs(token, "/users/me").assertStatus(200);
        assertThat(profile.json().at("/email").asString()).isEqualTo(email);
        assertThat(profile.json().at("/roleName").asString()).isEqualTo("USER");
        login(email, PASSWORD).assertStatus(200);
    }

    @Test
    void everyFieldIsRequired() throws Exception {
        String token = registerAndLogin(uniqueEmail());

        ApiResponse response = updateProfile(token, Map.of("firstName", " ", "address", "C")).assertStatus(400);

        assertThat(response.json().at("/errors").findValuesAsString("field"))
                .containsExactlyInAnyOrder("firstName", "lastName");
    }

    @Test
    void fieldsLongerThanTheirColumnsAreRefused() throws Exception {
        String token = registerAndLogin(uniqueEmail());

        ApiResponse response = updateProfile(token, Map.of("firstName", "x".repeat(256), "lastName", "B", "address", "C"))
                .assertStatus(400);

        assertThat(response.text()).isEqualTo("First name must be at most 255 characters long.");
    }

    @Test
    void needsALoggedInUser() throws Exception {
        updateProfile(null, NEW_PROFILE).assertStatus(401);
    }

    private ApiResponse updateProfile(String token, Map<String, String> body) throws Exception {
        return send(put(BASE + "/users/me"), token, body);
    }
}
