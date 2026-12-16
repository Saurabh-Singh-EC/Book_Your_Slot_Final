package com.codeWithSrb.bookyourslot.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Forgotten password, step 3: the key from the reset link and the new password. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ResetNotLoggedInUserPasswordDTO {

    @NotBlank(message = "Reset key is required")
    private String key;

    @NotBlank(message = "New password cannot be empty")
    private String newPassword;

    @NotBlank(message = "Confirm password cannot be empty")
    private String confirmNewPassword;
}
