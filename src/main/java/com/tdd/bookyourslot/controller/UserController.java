package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.HttpResponse;
import com.tdd.bookyourslot.dto.user.ResetLoggedInUserPasswordRequestDTO;
import com.tdd.bookyourslot.security.UserDetailsImpl;
import com.tdd.bookyourslot.service.UserInfoService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.tdd.bookyourslot.dto.user.UserDTOMapper.fromUserInfo;
import static com.tdd.bookyourslot.util.ResponseUtils.ok;

/** The logged-in user's own account ("me" is whoever the token belongs to). */
@RestController
@RequestMapping("/api/v1/users/me")
public class UserController {

    static final String PASSWORD_CHANGED_MESSAGE = "Password change successfully. Please use new password to login.";

    private final UserInfoService userInfoService;

    public UserController(UserInfoService userInfoService) {
        this.userInfoService = userInfoService;
    }

    @GetMapping
    public ResponseEntity<HttpResponse> profile(Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return ok("Profile retrieved", Map.of("user", fromUserInfo(user.getUserInfo(), user.getRole())));
    }

    @PostMapping("/password")
    public ResponseEntity<HttpResponse> changePassword(@RequestBody @Valid ResetLoggedInUserPasswordRequestDTO request,
                                                       Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        userInfoService.renewLoggedInUserPassword(request, user.getUserInfo());
        return ok(PASSWORD_CHANGED_MESSAGE);
    }
}
