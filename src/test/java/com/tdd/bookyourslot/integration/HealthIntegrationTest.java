package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.HealthEndpointGroups;

import static org.assertj.core.api.Assertions.assertThat;

/** The health endpoints Kubernetes probes: public, status only, and nothing else of Actuator exposed. */
class HealthIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private HealthEndpointGroups healthGroups;

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void answersUpWithoutAToken(String path) throws Exception {
        ApiResponse health = getUrl(null, path).assertStatus(200);

        assertThat(health.json().get("status").asText()).isEqualTo("UP");
    }

    @Test
    void showsNoDetailsAboutTheDatabaseOrServer() throws Exception {
        ApiResponse health = getUrl(null, "/actuator/health").assertStatus(200);

        // Spring Boot lists the probe groups' names; the checks behind them (database, disk) are never shown.
        assertThat(health.json().fieldNames()).toIterable().containsExactlyInAnyOrder("status", "groups");
        assertThat(health.json().get("groups").toString()).isEqualTo("[\"liveness\",\"readiness\"]");
        for (String path : new String[]{"/actuator/health/liveness", "/actuator/health/readiness"}) {
            assertThat(getUrl(null, path).json().fieldNames()).toIterable().containsExactly("status");
        }
    }

    @Test
    void readinessChecksTheDatabaseButLivenessDoesNot() {
        assertThat(healthGroups.get("readiness").isMember("db")).isTrue();
        assertThat(healthGroups.get("liveness").isMember("db")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"env", "beans", "configprops", "metrics", "loggers", "heapdump"})
    void otherActuatorEndpointsAreNotExposedEvenToAnAdmin(String endpoint) throws Exception {
        String admin = registerAdminAndLogin();

        assertThat(getUrl(admin, "/actuator/" + endpoint).status()).isEqualTo(404);
    }
}
