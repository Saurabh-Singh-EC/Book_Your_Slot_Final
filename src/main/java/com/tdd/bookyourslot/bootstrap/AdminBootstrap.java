package com.tdd.bookyourslot.bootstrap;

import com.tdd.bookyourslot.model.UserInfo;
import com.tdd.bookyourslot.repository.UserRepository;
import com.tdd.bookyourslot.service.UserInfoService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.Optional;

import static com.tdd.bookyourslot.enumeration.Role.ADMIN;

/**
 * Makes the registered account named by ADMIN_EMAIL an admin at startup. Emails are not verified, so only set it to an
 * account that has already registered: otherwise whoever registers that address first would become admin.
 */
@Component
@Slf4j
public class AdminBootstrap implements ApplicationRunner {

    private final String adminEmail;
    private final UserInfoService userInfoService;
    private final UserRepository userRepository;

    public AdminBootstrap(@Value("${app.admin-email:}") String adminEmail,
                          UserInfoService userInfoService,
                          UserRepository userRepository) {
        this.adminEmail = adminEmail == null ? "" : adminEmail.strip();
        this.userInfoService = userInfoService;
        this.userRepository = userRepository;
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
        UserInfo admin = user.get();
        if (admin.getRole() == ADMIN) {
            return;
        }
        // Their access tokens keep the old permissions until they log in again or refresh.
        admin.setRole(ADMIN);
        userRepository.save(admin);
        log.info("{} is now an admin (from ADMIN_EMAIL). Log in again to get admin access.", adminEmail);
    }
}
