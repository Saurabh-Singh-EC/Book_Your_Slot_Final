package com.tdd.bookyourslot.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_info")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "first_name", nullable = false)
    private String firstName;

    @Column(name = "last_name", nullable = false)
    private String lastName;

    @Column(nullable = false, unique = true)
    private String email;

    /** BCrypt hash, never the password itself. */
    @Column(nullable = false)
    private String password;

    @Column(nullable = false)
    private String address;

    /**
     * Goes up by one at every password change. Tokens carry the value they were issued with, and a token
     * whose value no longer matches is refused: changing the password signs out every existing session.
     */
    @Column(name = "token_version", nullable = false)
    private int tokenVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    /** When the email address was confirmed (EmailVerificationService); null until then. */
    @Column(name = "email_verified_at")
    private LocalDateTime emailVerifiedAt;

    /**
     * Optimistic locking: each save checks that the row still has the version it was read with and raises it, so a
     * save from an outdated copy fails (409) instead of writing old values back, such as over a deletion.
     */
    @Version
    @Setter(AccessLevel.NONE)
    private Long version;

    /** When the account was deleted at the user's request (AccountDeletionService); null while it exists. */
    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    /** A new account; it is a USER until made an admin (ADMIN_EMAIL, see AdminBootstrap). */
    public User(String firstName, String lastName, String email, String password, String address) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.password = password;
        this.address = address;
        this.role = Role.USER;
    }

    public boolean isEmailVerified() {
        return emailVerifiedAt != null;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    /**
     * Erases the person: the row stays only so their past bookings keep an owner. Existing tokens stop working, and
     * the email address is free to register again ({@code .invalid} is reserved, so no real address looks like it).
     */
    public void anonymize(String unusablePasswordHash, LocalDateTime now) {
        email = "deleted-" + id + "@invalid";
        firstName = "Deleted";
        lastName = "user";
        address = "";
        password = unusablePasswordHash;
        tokenVersion++;
        deletedAt = now;
    }
}
