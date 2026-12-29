package com.tdd.bookyourslot.integration;

import tools.jackson.databind.JsonNode;
import com.tdd.bookyourslot.bootstrap.AdminBootstrap;
import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import com.tdd.bookyourslot.repository.UserRepository;
import com.tdd.bookyourslot.service.EmailVerificationService;
import com.tdd.bookyourslot.service.UserService;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminBootstrapIntegrationTest extends AbstractIntegrationTest {

    private static final String ADMIN_PASSWORD = "Admin-password-2030";

    @Autowired private UserService userService;
    @Autowired private UserRepository userRepository;
    @Autowired private EmailVerificationService emailVerificationService;
    @Autowired private Validator validator;
    @Autowired private TransactionTemplate transactions;

    @Test
    void registeredAccountBecomesAdminAndKeepsItOnTheNextStartup() throws Exception {
        String email = uniqueEmail();
        String oldToken = registerAndLogin(email);

        bootstrap("  " + email + " ", "").run(null);

        assertThat(role(email)).isEqualTo("ADMIN");
        assertThat(verified(email)).isTrue();
        // Existing tokens keep the permissions they were issued with: log in again for admin access.
        getUrl(oldToken, "/api/v1/admin/screens").assertStatus(403);
        String newToken = login(email, PASSWORD).assertStatus(200).json().at("/access_token").asString();
        assertThat(getAs(newToken, "/users/me").json().at("/roleName").asString()).isEqualTo("ADMIN");

        assertThatCode(() -> bootstrap(email, "").run(null)).doesNotThrowAnyException();
        assertThat(role(email)).isEqualTo("ADMIN");
    }

    @Test
    void registeredButUnverifiedAccountIsVerifiedAndMadeAdmin() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);

        bootstrap(email, "").run(null);

        assertThat(role(email)).isEqualTo("ADMIN");
        assertThat(verified(email)).isTrue();
        login(email, PASSWORD).assertStatus(200);
    }

    @Test
    void twoInstancesStartingTogetherBothStartAndTheAccountIsAdmin() throws Exception {
        String email = uniqueEmail();
        register(email).assertStatus(201);
        Callable<Void> start = () -> {
            bootstrap(email, "").run(null);
            return null;
        };

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (Future<Void> instance : pool.invokeAll(List.of(start, start))) {
                instance.get(); // throws if that instance failed to start
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(role(email)).isEqualTo("ADMIN");
        assertThat(verified(email)).isTrue();
    }

    @Test
    void unregisteredOrBlankEmailChangesNothing() throws Exception {
        String bystander = uniqueEmail();
        registerAndLogin(bystander);
        String unregistered = uniqueEmail();

        assertThatCode(() -> bootstrap(unregistered, "").run(null)).doesNotThrowAnyException();
        assertThatCode(() -> bootstrap("", ADMIN_PASSWORD).run(null)).doesNotThrowAnyException();
        assertThatCode(() -> bootstrap(null, null).run(null)).doesNotThrowAnyException();

        assertThat(userService.findUserByEmail(unregistered)).isEmpty();
        assertThat(role(bystander)).isEqualTo("USER");
    }

    @Test
    void missingAccountIsCreatedAsAdminWithThePassword() throws Exception {
        String email = uniqueEmail();

        bootstrap(email, ADMIN_PASSWORD).run(null);

        String token = login(email, ADMIN_PASSWORD).assertStatus(200).json().at("/access_token").asString();
        JsonNode me = getAs(token, "/users/me").json();
        assertThat(me.at("/roleName").asString()).isEqualTo("ADMIN");
        assertThat(me.at("/email").asString()).isEqualTo(email);
        getUrl(token, "/api/v1/admin/screens").assertStatus(200);
        // The operator chose the address: verified, and no verification email.
        assertThat(verified(email)).isTrue();
        assertThat(mailbox().find(email)).isEmpty();

        assertThatCode(() -> bootstrap(email, ADMIN_PASSWORD).run(null)).doesNotThrowAnyException();
    }

    @Test
    void existingAccountKeepsItsOwnPassword() throws Exception {
        String email = uniqueEmail();
        registerAndLogin(email);

        bootstrap(email, ADMIN_PASSWORD).run(null);

        assertThat(role(email)).isEqualTo("ADMIN");
        login(email, PASSWORD).assertStatus(200);
        login(email, ADMIN_PASSWORD).assertStatus(400);
    }

    @Test
    void invalidPasswordStopsTheStartupWithoutCreatingTheAccount() {
        String email = uniqueEmail();
        String tooShort = "Short-1";

        assertThatThrownBy(() -> bootstrap(email, tooShort).run(null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("between 12 and 72 characters")
                .hasMessageNotContaining(tooShort);
        assertThat(userService.findUserByEmail(email)).isEmpty();
    }

    private AdminBootstrap bootstrap(String email, String password) {
        return new AdminBootstrap(email, password, userService, userRepository, emailVerificationService, validator, transactions);
    }

    private boolean verified(String email) {
        return jdbcTemplate.queryForObject("select email_verified_at is not null from user_info where email = ?",
                Boolean.class, email);
    }

    private String role(String email) {
        return jdbcTemplate.queryForObject("select role from user_info where email = ?", String.class, email);
    }
}
