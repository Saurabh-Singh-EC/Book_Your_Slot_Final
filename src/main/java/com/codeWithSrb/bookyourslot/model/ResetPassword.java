package com.codeWithSrb.bookyourslot.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** A password reset link sent to an email address, valid until {@link #expiresAt}. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "reset_password")
public class ResetPassword {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String email;

    private String resetUrl;

    @Column(name = "date")
    private LocalDateTime expiresAt;

    public ResetPassword(String email, String resetUrl, LocalDateTime expiresAt) {
        this.email = email;
        this.resetUrl = resetUrl;
        this.expiresAt = expiresAt;
    }
}
