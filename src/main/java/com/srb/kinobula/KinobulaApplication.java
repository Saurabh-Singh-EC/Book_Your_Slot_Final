package com.srb.kinobula;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * @EnableAsync: emails are sent in the background (see AccountMailer). @EnableScheduling: the daily removal of
 * accounts never verified (see UnverifiedAccountCleanup).
 */
@SpringBootApplication
@EnableAsync
@EnableScheduling
public class KinobulaApplication {

    public static void main(String[] args) {
        SpringApplication.run(KinobulaApplication.class, args);
    }
}
