package com.tdd.bookyourslot.controller;

import com.tdd.bookyourslot.dto.user.AccessTokenResponseDTO;
import com.tdd.bookyourslot.dto.user.EmailVerificationConfirmRequestDTO;
import com.tdd.bookyourslot.dto.user.EmailVerificationResendRequestDTO;
import com.tdd.bookyourslot.dto.user.LoginRequestDTO;
import com.tdd.bookyourslot.dto.user.LoginResponseDTO;
import com.tdd.bookyourslot.dto.user.RefreshTokenRequestDTO;
import com.tdd.bookyourslot.dto.user.PasswordResetConfirmRequestDTO;
import com.tdd.bookyourslot.dto.user.PasswordResetRequestDTO;
import com.tdd.bookyourslot.dto.user.UserResponseDTO;
import com.tdd.bookyourslot.dto.user.RegisterRequestDTO;
import com.tdd.bookyourslot.security.TokenProvider;
import com.tdd.bookyourslot.security.AuthenticatedUser;
import com.tdd.bookyourslot.service.EmailVerificationService;
import com.tdd.bookyourslot.service.ResetPasswordService;
import com.tdd.bookyourslot.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Getting into an account: register, verify the email address, log in, refresh the access token, reset a forgotten
 * password. All public.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final TokenProvider tokenProvider;
    private final UserService userService;
    private final EmailVerificationService emailVerificationService;
    private final ResetPasswordService resetPasswordService;
    private final AuthenticationManager authenticationManager;

    public AuthController(TokenProvider tokenProvider, UserService userService,
                          EmailVerificationService emailVerificationService, ResetPasswordService resetPasswordService,
                          AuthenticationManager authenticationManager) {
        this.tokenProvider = tokenProvider;
        this.userService = userService;
        this.emailVerificationService = emailVerificationService;
        this.resetPasswordService = resetPasswordService;
        this.authenticationManager = authenticationManager;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponseDTO registerNewUser(@RequestBody @Valid RegisterRequestDTO request) {
        return userService.registerNewUser(request);
    }

    @PostMapping("/email-verification/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmEmailVerification(@RequestBody @Valid EmailVerificationConfirmRequestDTO request) {
        emailVerificationService.confirm(request.key());
    }

    /** Same answer whether or not the email exists or is already verified, so accounts cannot be discovered. */
    @PostMapping("/email-verification/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resendEmailVerification(@RequestBody @Valid EmailVerificationResendRequestDTO request) {
        userService.findUserByEmail(request.email()).ifPresent(emailVerificationService::resendLink);
    }

    @PostMapping("/login")
    public LoginResponseDTO login(@RequestBody @Valid LoginRequestDTO request) {
        // A wrong email or password throws BadCredentialsException, answered by CentralExceptionHandler.
        Authentication authentication = authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password()));
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();

        return new LoginResponseDTO(tokenProvider.createAccessToken(user), tokenProvider.createRefreshToken(user),
                UserResponseDTO.from(user.getUser()));
    }

    /**
     * Exchanges a refresh token from login for a new access token, so the user stays logged in without
     * entering their password again. The refresh token itself is not renewed: after it expires, log in again.
     */
    @PostMapping("/refresh-token")
    public AccessTokenResponseDTO refreshToken(@RequestBody @Valid RefreshTokenRequestDTO request) {
        AuthenticatedUser user = tokenProvider.verifyRefreshToken(request.refreshToken());
        return new AccessTokenResponseDTO(tokenProvider.createAccessToken(user));
    }

    /** Same answer whether or not the email exists, so accounts cannot be discovered. */
    @PostMapping("/password-reset")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void requestPasswordReset(@RequestBody @Valid PasswordResetRequestDTO request) {
        userService.findUserByEmail(request.email()).ifPresent(resetPasswordService::sendLink);
    }

    @GetMapping("/password-reset/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verifyPasswordResetKey(@PathVariable String key) {
        userService.verifyPasswordKey(key);
    }

    @PostMapping("/password-reset/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void confirmPasswordReset(@RequestBody @Valid PasswordResetConfirmRequestDTO request) {
        userService.renewNotLoggedInUserPassword(request);
    }
}
