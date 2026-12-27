package com.tdd.bookyourslot.dto.user;

import com.tdd.bookyourslot.model.User;

/** A user as clients see it: never the password, and only the role's name (permissions stay on the server). */
public record UserResponseDTO(Long id, String firstName, String lastName, String email, String address, String roleName) {

    public static UserResponseDTO from(User user) {
        return new UserResponseDTO(user.getId(), user.getFirstName(), user.getLastName(), user.getEmail(),
                user.getAddress(), user.getRole().name());
    }
}
