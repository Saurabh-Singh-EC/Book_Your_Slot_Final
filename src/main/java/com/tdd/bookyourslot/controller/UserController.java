package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.HttpResponse;
import com.tdd.bookyourslot.dto.user.LoginRequestDTO;
import com.tdd.bookyourslot.dto.user.RefreshTokenRequestDTO;
import com.tdd.bookyourslot.dto.user.ResetLoggedInUserPasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.ResetNotLoggedInUserPasswordDTO;
import com.tdd.bookyourslot.dto.user.ResetPasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.UserInfoRegisterDTO;
import com.tdd.bookyourslot.security.TokenProvider;
import com.tdd.bookyourslot.security.UserDetailsImpl;
import com.tdd.bookyourslot.service.UserInfoService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.tdd.bookyourslot.dto.user.UserDTOMapper.fromUserInfo;
import static com.tdd.bookyourslot.util.ResponseUtils.created;
import static com.tdd.bookyourslot.util.ResponseUtils.ok;

@RestController
@RequestMapping("/api/v1/booking")
public class UserController {

    private static final String RESET_PASSWORD_MESSAGE = "If the email provided is linked to an account, you'll receive a password reset link shortly. Please check your inbox and spam folder.";
    private static final String RENEW_USER_PASSWORD_MESSAGE = "Password change successfully. Please use new password to login.";

    private final TokenProvider tokenProvider;
    private final UserInfoService userInfoService;
    private final AuthenticationManager authenticationManager;

    public UserController(TokenProvider tokenProvider, UserInfoService userInfoService, AuthenticationManager authenticationManager) {
        this.tokenProvider = tokenProvider;
        this.userInfoService = userInfoService;
        this.authenticationManager = authenticationManager;
    }

    @PostMapping("/register")
    public ResponseEntity<HttpResponse> registerNewUser(@RequestBody @Valid UserInfoRegisterDTO request) {
        return created("User Created successfully", Map.of("user", userInfoService.registerNewUser(request)));
    }

    @PostMapping("/login")
    public ResponseEntity<HttpResponse> login(@RequestBody @Valid LoginRequestDTO request) {
        // A wrong email or password throws BadCredentialsException, answered by CentralExceptionHandler.
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.getEmail(), request.getPassword()));
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();

        return ok("Login Successful", Map.of(
                "user", fromUserInfo(user.getUserInfo(), user.getRole()),
                "access_token", tokenProvider.createAccessToken(user),
                "refresh_token", tokenProvider.createRefreshToken(user)));
    }

    /**
     * Exchanges a refresh token from login for a new access token, so the user stays logged in without
     * entering their password again. The refresh token itself is not renewed: after it expires, log in again.
     */
    @PostMapping("/refresh-token")
    public ResponseEntity<HttpResponse> refreshToken(@RequestBody @Valid RefreshTokenRequestDTO request) {
        UserDetailsImpl user = tokenProvider.verifyRefreshToken(request.getRefreshToken());
        return ok("Token refreshed", Map.of("access_token", tokenProvider.createAccessToken(user)));
    }

    @GetMapping("/user/profile")
    public ResponseEntity<HttpResponse> profile(Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return ok("Profile retrieved", Map.of("user", fromUserInfo(user.getUserInfo(), user.getRole())));
    }

    @PostMapping("/user/reset-password")
    public ResponseEntity<HttpResponse> resetLoggedInUserPassword(@RequestBody @Valid ResetLoggedInUserPasswordRequestDTO request,
                                                                  Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        userInfoService.renewLoggedInUserPassword(request, user.getUserInfo());
        return ok(RENEW_USER_PASSWORD_MESSAGE);
    }

    /** Same answer whether or not the email exists, so accounts cannot be discovered. */
    @PostMapping("/reset-password")
    public ResponseEntity<HttpResponse> resetNotLoggedInUserPassword(@RequestBody @Valid ResetPasswordRequestDTO request) {
        userInfoService.findUserByEmail(request.getEmail()).ifPresent(userInfoService::generateResetPasswordLink);
        return ok(RESET_PASSWORD_MESSAGE);
    }

    @GetMapping("/verify/password/{key}")
    public ResponseEntity<HttpResponse> verifyResetPassword(@PathVariable String key) {
        return ok("Please reset your password.", Map.of("user", fromUserInfo(userInfoService.verifyPasswordKey(key))));
    }

    @PostMapping("/reset-password/key")
    public ResponseEntity<HttpResponse> resetNewPassword(@RequestBody @Valid ResetNotLoggedInUserPasswordDTO request) {
        userInfoService.renewNotLoggedInUserPassword(request);
        return ok(RENEW_USER_PASSWORD_MESSAGE);
    }
}
