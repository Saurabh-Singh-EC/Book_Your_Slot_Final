package com.tdd.bookyourslot.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** USER or ADMIN, with its comma-separated permissions. Both rows are inserted by migration V2__seed_roles.sql. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "role")
public class Role {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private int id;

    @Column(unique = true)
    private String name;

    private String permission;

    public Role(String name, String permission) {
        this.name = name;
        this.permission = permission;
    }
}
