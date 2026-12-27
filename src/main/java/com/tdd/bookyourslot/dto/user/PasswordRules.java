package com.tdd.bookyourslot.dto.user;

/**
 * Length is what makes a password hard to guess, so there is a minimum length and no rules about symbols or digits
 * (NIST SP 800-63B, OWASP). The maximum is BCrypt's: it ignores everything after 72 bytes. Spaces are not allowed
 * (a product decision); the rule applies to new passwords only, so older passwords with spaces still log in.
 */
public final class PasswordRules {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 72;
    public static final String LENGTH_MESSAGE = "Password must be between 12 and 72 characters long.";
    /** No whitespace of any kind, including non-breaking and other Unicode spaces. */
    public static final String NO_SPACES_PATTERN = "(?U)\\S*";
    public static final String NO_SPACES_MESSAGE = "Password cannot contain spaces.";

    private PasswordRules() {
    }
}
