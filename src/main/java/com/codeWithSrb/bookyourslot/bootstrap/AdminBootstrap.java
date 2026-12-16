package com.codeWithSrb.bookyourslot.bootstrap;

import com.codeWithSrb.bookyourslot.model.Role;
import com.codeWithSrb.bookyourslot.model.UserInfo;
import com.codeWithSrb.bookyourslot.service.RoleService;
import com.codeWithSrb.bookyourslot.service.UserInfoService;
import com.codeWithSrb.bookyourslot.service.UserRoleService;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Optional;

import static com.codeWithSrb.bookyourslot.enumeration.RoleName.ADMIN;

/**
 * Makes the account named by {@code app.admin-email} (the ADMIN_EMAIL environment variable) an admin at startup,
 * so the first admin can be created without touching the database.
 *
 * <p>The account must already be registered: register it, set ADMIN_EMAIL, then restart. Emails are not verified,
 * so never set ADMIN_EMAIL to an address that has not registered yet: whoever registers it first would become admin.
 * Removing or changing ADMIN_EMAIL later does not take the role away.
 */
@Component
@Slf4j
public class AdminBootstrap implements ApplicationRunner {

    private final String adminEmail;
    private final UserInfoService userInfoService;
    private final RoleService roleService;
    private final UserRoleService userRoleService;

    public AdminBootstrap(@Value("${app.admin-email:}") String adminEmail,
                          UserInfoService userInfoService,
                          RoleService roleService,
                          UserRoleService userRoleService) {
        this.adminEmail = StringUtils.trimToEmpty(adminEmail);
        this.userInfoService = userInfoService;
        this.roleService = roleService;
        this.userRoleService = userRoleService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminEmail.isEmpty()) {
            return;
        }
        Optional<UserInfo> user = userInfoService.findUserByEmail(adminEmail);
        if (user.isEmpty()) {
            log.warn("ADMIN_EMAIL {} has not registered yet. Register that account, then restart to make it an admin.", adminEmail);
            return;
        }
        int userId = user.get().getId();
        Role current = roleService.getRoleByUserId(userId);
        if (current != null && ADMIN.name().equals(current.getName())) {
            return;
        }
        Role admin = roleService.getRoleByName(ADMIN.name())
                .orElseThrow(() -> new IllegalStateException("The ADMIN role does not exist."));
        userRoleService.changeRole(userId, admin);
        log.info("{} is now an admin (from ADMIN_EMAIL). Log in again to get admin access.", adminEmail);
    }
}
