package com.tdd.bookyourslot.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;
import java.time.ZoneId;

/** The one clock every time rule uses. */
@Configuration
public class ClockConfig {

    // In the cinema's time zone, not the server's (containers run in UTC). Ticks in microseconds, the precision MySQL
    // stores (DATETIME(6)), so a time the API returns is exactly the one it later reads back. Linux clocks have
    // nanoseconds; without this the two would differ.
    @Bean
    Clock clock(@Value("${app.time-zone}") ZoneId cinemaZone) {
        return Clock.tick(Clock.system(cinemaZone), Duration.ofNanos(1_000));
    }
}
