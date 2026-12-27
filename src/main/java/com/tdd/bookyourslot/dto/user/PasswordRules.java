package com.tdd.bookyourslot.dto.user;

/**
 * Length is what makes a password hard to guess, so there is a minimum length and no rules about symbols or digits
 * (NIST SP 800-63B, OWASP). The maximum is BCrypt's: it ignores everything after 72 bytes, which with the allowed
 * characters is 72 characters. Only English letters, digits and keyboard symbols are allowed, no spaces (a product
 * decision); the rule applies to new passwords only, so older passwords outside it still log in.
 */
public final class PasswordRules {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 72;
    public static final String LENGTH_MESSAGE = "Password must be between 12 and 72 characters long.";
    /** Printable ASCII without the space (! to ~): no accented letters, other scripts, emoji or whitespace. */
    public static final String ALLOWED_CHARACTERS_PATTERN = "[\\x21-\\x7E]*";
    public static final String ALLOWED_CHARACTERS_MESSAGE =
            "Password can only contain English letters, digits and special characters, and no spaces.";

    private PasswordRules() {
    }
}
