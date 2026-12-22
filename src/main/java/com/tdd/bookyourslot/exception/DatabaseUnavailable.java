package com.tdd.bookyourslot.exception;

import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;

/**
 * Recognises a database that cannot be reached, answered with 503: the request can succeed later, it is not a bug.
 * The whole cause chain is checked because Spring Security wraps the error during login.
 */
public final class DatabaseUnavailable {

    public static final String MESSAGE = "The service is temporarily unavailable. Please try again shortly.";

    private DatabaseUnavailable() {
    }

    public static boolean isCauseOf(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof DataAccessResourceFailureException || cause instanceof CannotCreateTransactionException) {
                return true;
            }
        }
        return false;
    }
}
