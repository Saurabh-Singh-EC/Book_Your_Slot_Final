package com.tdd.bookyourslot.mail;

/** Published when a reset link is created; the email is sent once the link is saved. */
public record PasswordResetRequested(int userId, String email, String link) {
}
