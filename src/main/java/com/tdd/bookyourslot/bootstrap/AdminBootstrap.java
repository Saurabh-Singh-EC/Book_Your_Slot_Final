package com.tdd.bookyourslot.bootstrap;

import com.tdd.bookyourslot.model.Role;
import com.tdd.bookyourslot.model.UserInfo;
import com.tdd.bookyourslot.service.RoleService;
import com.tdd.bookyourslot.service.UserInfoService;
import com.tdd.bookyourslot.service.UserRoleService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Optional;

import static com.tdd.bookyourslot.enumeration.RoleName.ADMIN;

/**
 * Makes the registered account named by ADMIN_EMAIL an admin at startup. Emails are not verified, so only set it to an
 * account that has already registered: otherwise whoever registers that address first would become admin.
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
        this.adminEmail = adminEmail == null ? "" : adminEmail.strip();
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
