package com.codeWithSrb.bookyourslot.integration;

import com.codeWithSrb.bookyourslot.bootstrap.AdminBootstrap;
import com.codeWithSrb.bookyourslot.integration.support.AbstractIntegrationTest;
import com.codeWithSrb.bookyourslot.service.RoleService;
import com.codeWithSrb.bookyourslot.service.UserInfoService;
import com.codeWithSrb.bookyourslot.service.UserRoleService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** ADMIN_EMAIL: making the first admin at startup. */
class AdminBootstrapIntegrationTest extends AbstractIntegrationTest {

    @Autowired private UserInfoService userInfoService;
    @Autowired private RoleService roleService;
    @Autowired private UserRoleService userRoleService;

    @Test
    void registeredAccountBecomesAdminAndKeepsItOnTheNextStartup() throws Exception {
        String email = uniqueEmail();
        String oldToken = registerAndLogin(email);

        bootstrap("  " + email + " ").run(null);

        assertThat(role(email)).isEqualTo("ADMIN");
        // Existing tokens keep the permissions they were issued with: log in again for admin access.
        assertThat(call(get("/api/v1/admin/screens")
                .header("Authorization", "Bearer " + oldToken)).status()).isEqualTo(403);
        String newToken = login(email, PASSWORD).assertStatus(200).json().at("/data/access_token").asText();
        assertThat(getAs(newToken, "/user/profile").json().at("/data/user/roleName").asText()).isEqualTo("ADMIN");

        assertThatCode(() -> bootstrap(email).run(null)).doesNotThrowAnyException();
        assertThat(role(email)).isEqualTo("ADMIN");
    }

    @Test
    void unregisteredOrBlankEmailChangesNothing() throws Exception {
        String bystander = uniqueEmail();
        registerAndLogin(bystander);

        assertThatCode(() -> bootstrap(uniqueEmail()).run(null)).doesNotThrowAnyException();
        assertThatCode(() -> bootstrap("").run(null)).doesNotThrowAnyException();
        assertThatCode(() -> bootstrap(null).run(null)).doesNotThrowAnyException();

        assertThat(role(bystander)).isEqualTo("USER");
    }

    private AdminBootstrap bootstrap(String email) {
        return new AdminBootstrap(email, userInfoService, roleService, userRoleService);
    }

    private String role(String email) {
        return jdbcTemplate.queryForObject("""
                select r.name from user_role ur join role r on r.id = ur.fk_role_id
                join user_info u on u.id = ur.fk_user_id where u.email = ?""", String.class, email);
    }
}
