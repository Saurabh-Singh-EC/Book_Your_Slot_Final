package com.tdd.bookyourslot;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

/** @EnableAsync: emails are sent in the background (see PasswordResetMailer). */
@SpringBootApplication
@EnableAsync
public class BookYourSlotApplication {

    public static void main(String[] args) {
        SpringApplication.run(BookYourSlotApplication.class, args);
    }
}
