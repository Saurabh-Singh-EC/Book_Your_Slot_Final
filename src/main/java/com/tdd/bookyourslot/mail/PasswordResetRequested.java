package com.tdd.bookyourslot.mail;

/** Published when a reset link is created; the email is sent once the link is saved. */
public record PasswordResetRequested(Long userId, String email, String link) {

    /** Without the address and the link (a working reset link), in case the event is ever logged. */
    @Override
    public String toString() {
        return "PasswordResetRequested[userId=" + userId + "]";
    }
}
