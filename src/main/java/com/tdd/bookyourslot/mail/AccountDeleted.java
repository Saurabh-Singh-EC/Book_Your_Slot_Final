package com.tdd.bookyourslot.mail;

/** Published when an account is deleted, with its address from before; the email is sent once the deletion commits. */
public record AccountDeleted(Long userId, String email) {

    /** Without the address (the account's data is erased), in case the event is ever logged. */
    @Override
    public String toString() {
        return "AccountDeleted[userId=" + userId + "]";
    }
}
