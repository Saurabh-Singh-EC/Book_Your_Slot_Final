package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.user.ChangePasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.UserResponseDTO;
import com.tdd.bookyourslot.security.UserDetailsImpl;
import com.tdd.bookyourslot.service.UserInfoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;


/** The logged-in user's own account ("me" is whoever the token belongs to). */
@RestController
@RequestMapping("/api/v1/users/me")
public class UserController {

    private final UserInfoService userInfoService;

    public UserController(UserInfoService userInfoService) {
        this.userInfoService = userInfoService;
    }

    @GetMapping
    public UserResponseDTO profile(Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return UserResponseDTO.from(user.getUserInfo(), user.getRole());
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@RequestBody @Valid ChangePasswordRequestDTO request, Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        userInfoService.renewLoggedInUserPassword(request, user.getUserInfo());
    }
}
