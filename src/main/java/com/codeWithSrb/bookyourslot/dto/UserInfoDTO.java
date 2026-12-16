package com.codeWithSrb.bookyourslot.dto;

import lombok.Data;
import lombok.NoArgsConstructor;

/** A user as returned by the API: no password. */
@Data
@NoArgsConstructor
public class UserInfoDTO {

    private int id;
    private String firstName;
    private String lastName;
    private String email;
    private String address;
    private String roleName;
    private String permissions;
}
