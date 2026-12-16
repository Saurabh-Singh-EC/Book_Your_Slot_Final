package com.codeWithSrb.bookyourslot.exception;

/** Messages used by more than one service, so the same situation always reads the same to the client. */
public final class ErrorMessages {

    public static final String MOVIE_NOT_FOUND = "Movie not found.";
    public static final String SHOWTIME_NOT_FOUND = "Showtime not found.";

    private ErrorMessages() {
    }
}
