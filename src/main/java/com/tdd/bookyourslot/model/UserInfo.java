package com.tdd.bookyourslot.model;

import com.tdd.bookyourslot.enumeration.Role;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "user_info")
public class UserInfo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int id;

    @Column(name = "first_name")
    private String firstName;

    @Column(name = "last_name")
    private String lastName;

    @Column(unique = true)
    private String email;

    /** BCrypt hash, never the password itself. */
    private String password;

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

    /** A new account; it is a USER until made an admin (ADMIN_EMAIL, see AdminBootstrap). */
    public UserInfo(String firstName, String lastName, String email, String password, String address) {
        this.firstName = firstName;
        this.lastName = lastName;
        this.email = email;
        this.password = password;
        this.address = address;
        this.role = Role.USER;
    }
}
