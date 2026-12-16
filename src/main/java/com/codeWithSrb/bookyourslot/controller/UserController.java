package com.codeWithSrb.bookyourslot.controller;

import com.codeWithSrb.bookyourslot.config.UserDetailsImpl;
import com.codeWithSrb.bookyourslot.dto.LoginRequestDTO;
import com.codeWithSrb.bookyourslot.dto.ResetLoggedInUserPasswordRequestDTO;
import com.codeWithSrb.bookyourslot.dto.ResetNotLoggedInUserPasswordDTO;
import com.codeWithSrb.bookyourslot.dto.ResetPasswordRequestDTO;
import com.codeWithSrb.bookyourslot.dto.UserInfoRegisterDTO;
import com.codeWithSrb.bookyourslot.model.HttpResponse;
import com.codeWithSrb.bookyourslot.provider.TokenProvider;
import com.codeWithSrb.bookyourslot.service.Authenticator;
import com.codeWithSrb.bookyourslot.service.UserInfoService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

import static com.codeWithSrb.bookyourslot.dtomapper.UserDTOMapper.fromUserInfo;
import static com.codeWithSrb.bookyourslot.util.ResponseUtils.ok;
import static java.time.LocalDateTime.now;
import static org.springframework.http.HttpStatus.CREATED;
import static org.springframework.http.HttpStatus.NOT_FOUND;

/** Registration, login, profile and passwords. */
@RestController
@RequestMapping("/api/v1/booking")
public class UserController {

    private static final String RESET_PASSWORD_MESSAGE = "If the email provided is linked to an account, you'll receive a password reset link shortly. Please check your inbox and spam folder.";
    private static final String RENEW_USER_PASSWORD_MESSAGE = "Password change successfully. Please use new password to login.";

    private final TokenProvider tokenProvider;
    private final UserInfoService userInfoService;
    private final Authenticator authenticator;

    public UserController(TokenProvider tokenProvider, UserInfoService userInfoService, Authenticator authenticator) {
        this.tokenProvider = tokenProvider;
        this.userInfoService = userInfoService;
        this.authenticator = authenticator;
    }

    @PostMapping("/register")
    public ResponseEntity<HttpResponse> registerNewUser(@RequestBody @Valid UserInfoRegisterDTO request) {
        return ResponseEntity.ok()
                .body(HttpResponse.builder()
                        .timeStamp(now().toString())
                        .httpStatus(CREATED)
                        .statusCode(CREATED.value())
                        .message("User Created successfully")
                        .data(Map.of("user", userInfoService.registerNewUser(request)))
                        .build());
    }

    @PostMapping("/login")
    public ResponseEntity<HttpResponse> login(@RequestBody @Valid LoginRequestDTO request) {
        Authentication authentication = authenticator.authenticate(request.getEmail(), request.getPassword());
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();

        return ok("Login Successful", Map.of(
                "user", fromUserInfo(user.getUserInfo(), user.getRole()),
                "access_token", tokenProvider.createAccessToken(user),
                "refresh_token", tokenProvider.createRefreshToken(user)));
    }

    @GetMapping("/user/profile")
    public ResponseEntity<HttpResponse> profile(Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        return ok("Profile retrieved", Map.of("user", fromUserInfo(user.getUserInfo(), user.getRole())));
    }

    /** Change the password of the logged-in user. */
    @PostMapping("/user/reset-password")
    public ResponseEntity<HttpResponse> resetLoggedInUserPassword(@RequestBody @Valid ResetLoggedInUserPasswordRequestDTO request,
                                                                  Authentication authentication) {
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();
        userInfoService.renewLoggedInUserPassword(request, user.getUserInfo());
        return ok(RENEW_USER_PASSWORD_MESSAGE);
    }

    /** Forgotten password, step 1: send a reset link. Same answer whether or not the email exists. */
    @PostMapping("/reset-password")
    public ResponseEntity<HttpResponse> resetNotLoggedInUserPassword(@RequestBody @Valid ResetPasswordRequestDTO request) {
        userInfoService.findUserByEmail(request.getEmail()).ifPresent(userInfoService::generateResetPasswordLink);
        return ok(RESET_PASSWORD_MESSAGE);
    }

    /** Forgotten password, step 2: the link from the email is opened. */
    @GetMapping("/verify/password/{key}")
    public ResponseEntity<HttpResponse> verifyResetPassword(@PathVariable String key) {
        return ok("Please reset your password.", Map.of("user", fromUserInfo(userInfoService.verifyPasswordKey(key))));
    }

    /** Forgotten password, step 3: the new password is submitted with the key from the link. */
    @PostMapping("/reset-password/key")
    public ResponseEntity<HttpResponse> resetNewPassword(@RequestBody ResetNotLoggedInUserPasswordDTO request) {
        userInfoService.renewNotLoggedInUserPassword(request);
        return ok(RENEW_USER_PASSWORD_MESSAGE);
    }

    @RequestMapping("/error")
    public ResponseEntity<HttpResponse> handleError(HttpServletRequest request) {
        return ResponseEntity.badRequest()
                .body(HttpResponse.builder()
                        .timeStamp(now().toString())
                        .httpStatus(NOT_FOUND)
                        .statusCode(NOT_FOUND.value())
                        .reason("There is no mapping for a " + request.getMethod() + " on the server")
                        .build());
    }
}
