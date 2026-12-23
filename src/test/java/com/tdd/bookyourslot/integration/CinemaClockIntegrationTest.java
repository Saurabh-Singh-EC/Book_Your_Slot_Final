package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** Show times are the cinema's local times, so every rule must read the clock in its zone, whatever the server's is. */
class CinemaClockIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZURICH = ZoneId.of("Europe/Zurich");

    @Autowired private Clock clock;

    @Test
    void theClockTellsTheTimeAtTheCinemaNotOnTheServer() {
        assertThat(clock.getZone()).isEqualTo(ZURICH);
        LocalDateTime cinemaTime = LocalDateTime.now(clock);
        LocalDateTime zurichTime = LocalDateTime.now(ZURICH);
        assertThat(Duration.between(cinemaTime, zurichTime).abs()).isLessThan(Duration.ofSeconds(5));
    }
}
