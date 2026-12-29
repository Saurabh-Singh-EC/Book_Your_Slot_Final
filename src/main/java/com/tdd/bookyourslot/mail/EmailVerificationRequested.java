package com.tdd.bookyourslot.mail;

/** Published when a verification link is created; the email is sent once the link is saved. */
public record EmailVerificationRequested(Long userId, String email, String link) {

    /** Without the address and the link (a working verification link), in case the event is ever logged. */
    @Override
    public String toString() {
        return "EmailVerificationRequested[userId=" + userId + "]";
    }
}
