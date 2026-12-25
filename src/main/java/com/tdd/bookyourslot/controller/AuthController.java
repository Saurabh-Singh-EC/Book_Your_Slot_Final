package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.user.AccessTokenResponseDTO;
import com.tdd.bookyourslot.dto.user.LoginRequestDTO;
import com.tdd.bookyourslot.dto.user.LoginResponseDTO;
import com.tdd.bookyourslot.dto.user.RefreshTokenRequestDTO;
import com.tdd.bookyourslot.dto.user.ResetNotLoggedInUserPasswordDTO;
import com.tdd.bookyourslot.dto.user.ResetPasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.UserInfoDTO;
import com.tdd.bookyourslot.dto.user.UserInfoRegisterDTO;
import com.tdd.bookyourslot.security.TokenProvider;
import com.tdd.bookyourslot.security.UserDetailsImpl;
import com.tdd.bookyourslot.service.UserInfoService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import static com.tdd.bookyourslot.dto.user.UserDTOMapper.fromUserInfo;

/** Getting into an account: register, log in, refresh the access token, reset a forgotten password. All public. */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final TokenProvider tokenProvider;
    private final UserInfoService userInfoService;
    private final AuthenticationManager authenticationManager;

    public AuthController(TokenProvider tokenProvider, UserInfoService userInfoService, AuthenticationManager authenticationManager) {
        this.tokenProvider = tokenProvider;
        this.userInfoService = userInfoService;
        this.authenticationManager = authenticationManager;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserInfoDTO registerNewUser(@RequestBody @Valid UserInfoRegisterDTO request) {
        return userInfoService.registerNewUser(request);
    }

    @PostMapping("/login")
    public LoginResponseDTO login(@RequestBody @Valid LoginRequestDTO request) {
        // A wrong email or password throws BadCredentialsException, answered by CentralExceptionHandler.
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.getEmail(), request.getPassword()));
        UserDetailsImpl user = (UserDetailsImpl) authentication.getPrincipal();

        return new LoginResponseDTO(tokenProvider.createAccessToken(user), tokenProvider.createRefreshToken(user),
                fromUserInfo(user.getUserInfo(), user.getRole()));
    }

    /**
     * Exchanges a refresh token from login for a new access token, so the user stays logged in without
     * entering their password again. The refresh token itself is not renewed: after it expires, log in again.
     */
    @PostMapping("/refresh-token")
    public AccessTokenResponseDTO refreshToken(@RequestBody @Valid RefreshTokenRequestDTO request) {
        UserDetailsImpl user = tokenProvider.verifyRefreshToken(request.getRefreshToken());
        return new AccessTokenResponseDTO(tokenProvider.createAccessToken(user));
    }

    /** Same answer whether or not the email exists, so accounts cannot be discovered. */
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestPasswordReset(@RequestBody @Valid ResetPasswordRequestDTO request) {
        userInfoService.findUserByEmail(request.getEmail()).ifPresent(userInfoService::generateResetPasswordLink);
    }

    @GetMapping("/password-reset/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifyPasswordResetKey(@PathVariable String key) {
        userInfoService.verifyPasswordKey(key);
    }

    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmPasswordReset(@RequestBody @Valid ResetNotLoggedInUserPasswordDTO request) {
        userInfoService.renewNotLoggedInUserPassword(request);
    }
}
