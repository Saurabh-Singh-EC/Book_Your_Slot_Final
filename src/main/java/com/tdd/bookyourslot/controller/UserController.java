package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.user.ResetLoggedInUserPasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.UserInfoDTO;
import com.tdd.bookyourslot.security.UserDetailsImpl;
import com.tdd.bookyourslot.service.UserInfoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import static com.tdd.bookyourslot.dto.user.UserDTOMapper.fromUserInfo;

/** The logged-in user's own account ("me" is whoever the token belongs to). */
@RestController
@RequestMapping("/api/v1/users/me")
public class UserController {

    private final UserInfoService userInfoService;

    public UserController(UserInfoService userInfoService) {
        this.userInfoService = userInfoService;
    }

    @GetMapping
    public UserInfoDTO profile(Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return fromUserInfo(user.getUserInfo(), user.getRole());
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@RequestBody @Valid ResetLoggedInUserPasswordRequestDTO request, Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        userInfoService.renewLoggedInUserPassword(request, user.getUserInfo());
    }
}
