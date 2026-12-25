package com.tdd.bookyourslot.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** A password reset link waiting to be used. Only a hash of its key is stored, so the table gives no working links. */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "reset_password")
public class ResetPassword {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String email;

    /** SHA-256 of the key in the link, in hex. */
    @Column(name = "key_hash", nullable = false, unique = true, length = 64)
    private String keyHash;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    public ResetPassword(String email, String keyHash, LocalDateTime expiresAt) {
        this.email = email;
        this.keyHash = keyHash;
        this.expiresAt = expiresAt;
    }
}
