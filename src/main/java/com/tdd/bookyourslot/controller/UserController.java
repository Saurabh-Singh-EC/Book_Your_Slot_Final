package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.user.ChangePasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.DeleteAccountRequestDTO;
import com.tdd.bookyourslot.dto.user.UpdateProfileRequestDTO;
import com.tdd.bookyourslot.dto.user.UserResponseDTO;
import com.tdd.bookyourslot.security.AuthenticatedUser;
import com.tdd.bookyourslot.service.AccountDeletionService;
import com.tdd.bookyourslot.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/** The logged-in user's own account ("me" is whoever the token belongs to). */
@RestController
@RequestMapping("/api/v1/users/me")
public class UserController {

    private final UserService userService;
    private final AccountDeletionService accountDeletionService;

    public UserController(UserService userService, AccountDeletionService accountDeletionService) {
        this.userService = userService;
        this.accountDeletionService = accountDeletionService;
    }

    @GetMapping
    public UserResponseDTO profile(Authentication authentication) {
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        return UserResponseDTO.from(user.getUser());
    }

    @PutMapping
    public UserResponseDTO updateProfile(@RequestBody @Valid UpdateProfileRequestDTO request, Authentication authentication) {
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        return userService.updateProfile(user.getUser().getId(), request);
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@RequestBody @Valid ChangePasswordRequestDTO request, Authentication authentication) {
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        userService.renewLoggedInUserPassword(request, user.getUser());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount(@RequestBody @Valid DeleteAccountRequestDTO request, Authentication authentication) {
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        accountDeletionService.deleteAccount(user.getUser().getId(), request.password());
    }
}
