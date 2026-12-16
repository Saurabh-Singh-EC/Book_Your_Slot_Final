package com.codeWithSrb.bookyourslot.dto.admin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Why the show is cancelled. Customers see it in their bookings and notifications. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CancelShowtimeRequestDTO {

    @NotBlank(message = "Reason is required")
    @Size(max = 500, message = "Reason must be at most 500 characters")
    private String reason;
}
