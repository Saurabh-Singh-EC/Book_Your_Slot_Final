package com.tdd.bookyourslot.bootstrap;

import com.tdd.bookyourslot.dto.user.RegisterRequestDTO;
import com.tdd.bookyourslot.exception.ApiException;
import com.tdd.bookyourslot.model.User;
import com.tdd.bookyourslot.repository.UserRepository;
import com.tdd.bookyourslot.service.EmailVerificationService;
import com.tdd.bookyourslot.service.UserService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static com.tdd.bookyourslot.model.Role.ADMIN;

/**
 * Makes sure the account named by ADMIN_EMAIL exists and is an admin, at startup: before the app reports itself
 * ready, so nobody can register that address first. A missing account is created with ADMIN_PASSWORD; an existing
 * one only gets the admin role, and its password is never changed, so a password changed or reset later stays.
 * Without ADMIN_PASSWORD a missing account is not created: register it, then restart. The operator chose the address,
 * so the account counts as verified and gets no verification email.
 */
@Component
@Slf4j
public class AdminBootstrap implements ApplicationRunner {

    private final String adminEmail;
    private final String adminPassword;
    private final UserService userService;
    private final UserRepository userRepository;
    private final EmailVerificationService emailVerificationService;
    private final Validator validator;
    private final TransactionTemplate transactions;

    public AdminBootstrap(@Value("${app.admin-email:}") String adminEmail,
                          @Value("${app.admin-password:}") String adminPassword,
                          UserService userService,
                          UserRepository userRepository,
                          EmailVerificationService emailVerificationService,
                          Validator validator,
                          TransactionTemplate transactions) {
        this.adminEmail = adminEmail == null ? "" : adminEmail.strip();
        this.adminPassword = adminPassword == null ? "" : adminPassword;
        this.userService = userService;
        this.userRepository = userRepository;
        this.emailVerificationService = emailVerificationService;
        this.validator = validator;
        this.transactions = transactions;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminEmail.isEmpty()) {
            return;
        }
        if (userService.findUserByEmail(adminEmail).isEmpty() && !adminPassword.isEmpty()) {
            create();
        }
        try {
            transactions.executeWithoutResult(status -> makeAdmin());
        } catch (OptimisticLockingFailureException e) {
            // The account changed between our read and our save, e.g. another copy of the app starting at the same
            // moment made it an admin: read it again and try once more.
            log.info("The admin account {} changed meanwhile; trying again.", adminEmail);
            transactions.executeWithoutResult(status -> makeAdmin());
        }
    }

    /** One transaction, so verifying and promoting change one copy of the account and are saved together. */
    private void makeAdmin() {
        Optional<User> user = userService.findUserByEmail(adminEmail);
        if (user.isEmpty()) {
            log.warn("ADMIN_EMAIL {} has not registered yet. Set ADMIN_PASSWORD, or register that account, then restart.", adminEmail);
            return;
        }
        User admin = user.get();
        emailVerificationService.markVerified(admin);
        if (admin.getRole() == ADMIN) {
            return;
        }
        // Their access tokens keep the old permissions until they log in again or refresh.
        admin.setRole(ADMIN);
        userRepository.save(admin);
        log.info("{} is now an admin (from ADMIN_EMAIL). Log in again to get admin access.", adminEmail);
    }

    private void create() {
        // Name and address are placeholders the admin can change with PUT /api/v1/users/me.
        RegisterRequestDTO request = new RegisterRequestDTO("BookYourSlot", "Admin", adminEmail, adminPassword, "Not set");
        Set<ConstraintViolation<RegisterRequestDTO>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            // A wrong setting must stop the app, not start it without an admin. The messages never contain the password.
            throw new IllegalStateException("ADMIN_EMAIL or ADMIN_PASSWORD is invalid: " + violations.stream()
                    .map(ConstraintViolation::getMessage).sorted().collect(Collectors.joining(" ")));
        }
        try {
            userService.registerVerifiedUser(request);
            log.info("Created the admin account {} (from ADMIN_EMAIL and ADMIN_PASSWORD).", adminEmail);
        } catch (ApiException e) {
            // Another copy of the app, starting at the same moment, created it first: it only needs the role.
            log.info("The admin account {} was created by another instance.", adminEmail);
        }
    }
}
