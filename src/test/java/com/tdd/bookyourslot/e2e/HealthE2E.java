package com.tdd.bookyourslot.e2e;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.hamcrest.Matchers.equalTo;

/** The health endpoints the deployment platform probes. Read-only, so safe against any environment. */
class HealthE2E extends E2ESupport {

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void isUpWithoutAToken(String path) {
        anonymous().get(path).then().statusCode(200).body("status", equalTo("UP"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/env", "/actuator/beans", "/actuator/configprops"})
    void exposesNothingElseOfActuator(String path) {
        asAdmin().get(path).then().statusCode(404);
    }
}
