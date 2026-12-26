package com.tdd.bookyourslot.service;

import com.tdd.bookyourslot.dto.user.ResetLoggedInUserPasswordRequestDTO;
import com.tdd.bookyourslot.dto.user.ResetNotLoggedInUserPasswordDTO;
import com.tdd.bookyourslot.dto.user.UserInfoDTO;
import com.tdd.bookyourslot.dto.user.UserInfoRegisterDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.mail.PasswordResetMailer;
import com.tdd.bookyourslot.mail.PasswordResetRequested;
import com.tdd.bookyourslot.model.ResetPassword;
import com.tdd.bookyourslot.model.Role;
import com.tdd.bookyourslot.model.UserInfo;
import com.tdd.bookyourslot.model.UserRole;
import com.tdd.bookyourslot.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

import static com.tdd.bookyourslot.dto.user.UserDTOMapper.fromUserInfo;
import static com.tdd.bookyourslot.dto.user.UserDTOMapper.fromUserInfoRegisterDTO;
import static com.tdd.bookyourslot.enumeration.RoleName.USER;

@Service
@Slf4j
public class UserInfoService {

    private static final String PASSWORD_RESET_LINK_EXPIRED_MESSAGE = "Password reset link is expired. Please reset your password again.";
    private static final String GENERIC_ERROR_MESSAGE = "Something went wrong. Please try again.";
    private static final String NEW_PASSWORD_MISMATCH_ERROR_MESSAGE = "The new password and confirmation password do not match. Please try again.";
    private static final String EMAIL_ALREADY_USED_ERROR_MESSAGE = "Email already used. Please use a new email and try again.";
    private static final String ROLE_NOT_FOUND_ERROR_MESSAGE = "Role not found";
    private static final String OLD_PASSWORD_MISMATCH_ERROR_MESSAGE = "The old password is incorrect. Please try again.";
    private static final String UNABLE_TO_RESET_PASSWORD = "Unable to reset password. Please try again.";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RoleService roleService;
    private final UserRoleService userRoleService;
    private final ResetPasswordService resetPasswordService;
    private final ApplicationEventPublisher events;

    public UserInfoService(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           RoleService roleService,
                           UserRoleService userRoleService,
                           ResetPasswordService resetPasswordService,
                           ApplicationEventPublisher events) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.roleService = roleService;
        this.userRoleService = userRoleService;
        this.resetPasswordService = resetPasswordService;
        this.events = events;
    }

    @Transactional
    public UserInfoDTO registerNewUser(UserInfoRegisterDTO request) {
        if (findUserByEmail(request.getEmail()).isPresent()) {
            throw ApiException.conflict(EMAIL_ALREADY_USED_ERROR_MESSAGE);
        }
        UserInfo userInfo = fromUserInfoRegisterDTO(request);
        userInfo.setPassword(passwordEncoder.encode(userInfo.getPassword()));

        try {
            Role role = roleService.getRoleByName(USER.name())
                    .orElseThrow(() -> new ApiException(ROLE_NOT_FOUND_ERROR_MESSAGE));
            UserRole saved = userRoleService.saveNewUserRole(new UserRole(userInfo, role));
            return fromUserInfo(saved.getUserInfo(), saved.getRole());
        } catch (DataIntegrityViolationException e) {
            // Someone registered the same email at the same moment: the unique key on email refused the second one.
            throw ApiException.conflict(EMAIL_ALREADY_USED_ERROR_MESSAGE);
        }
    }

    public Optional<UserInfo> findUserByEmail(String email) {
        return userRepository.findByEmail(email);
    }

    /** The link is emailed by {@link PasswordResetMailer} once this transaction commits; it is never logged. */
    @Transactional
    public void generateResetPasswordLink(UserInfo userInfo) {
        String link = resetPasswordService.createResetLink(userInfo.getEmail());
        events.publishEvent(new PasswordResetRequested(userInfo.getId(), userInfo.getEmail(), link));
        log.info("Password reset link created for user {}", userInfo.getId());
    }

    /** Only says whether the link can still be used: whoever holds a link learns nothing about the account. */
    @Transactional(readOnly = true)
    public void verifyPasswordKey(String key) {
        if (resetPasswordService.isLinkExpired(key)) {
            throw ApiException.badRequest(PASSWORD_RESET_LINK_EXPIRED_MESSAGE);
        }
    }

    @Transactional
    public void renewNotLoggedInUserPassword(ResetNotLoggedInUserPasswordDTO request) {
        validateNewPassword(request.getNewPassword(), request.getConfirmNewPassword());

        ResetPassword link = resetPasswordService.findLink(request.getKey())
                .orElseThrow(() -> ApiException.badRequest(UNABLE_TO_RESET_PASSWORD));
        // Same expiry rule as the verify endpoint: the link must still be valid when the new password is submitted.
        if (resetPasswordService.isLinkExpired(request.getKey())) {
            throw ApiException.badRequest(PASSWORD_RESET_LINK_EXPIRED_MESSAGE);
        }

        UserInfo userInfo = findUserByEmail(link.getEmail()).orElseThrow(() -> new ApiException(GENERIC_ERROR_MESSAGE));
        updatePassword(userInfo, request.getNewPassword());
        resetPasswordService.deleteLinksOf(userInfo.getEmail());
    }

    @Transactional
    public void renewLoggedInUserPassword(ResetLoggedInUserPasswordRequestDTO request, UserInfo userInfo) {
        if (!passwordEncoder.matches(request.getOldPassword(), userInfo.getPassword())) {
            throw ApiException.badRequest(OLD_PASSWORD_MISMATCH_ERROR_MESSAGE);
        }
        validateNewPassword(request.getNewPassword(), request.getConfirmNewPassword());
        updatePassword(userInfo, request.getNewPassword());
    }

    private static void validateNewPassword(String newPassword, String confirmNewPassword) {
        if (!newPassword.equals(confirmNewPassword)) {
            throw ApiException.badRequest(NEW_PASSWORD_MISMATCH_ERROR_MESSAGE);
        }
    }

    /** Also signs out every existing session: tokens issued with the previous token version are refused. */
    private void updatePassword(UserInfo userInfo, String newPassword) {
        userInfo.setPassword(passwordEncoder.encode(newPassword));
        userInfo.setTokenVersion(userInfo.getTokenVersion() + 1);
        userRepository.save(userInfo);
    }
}
