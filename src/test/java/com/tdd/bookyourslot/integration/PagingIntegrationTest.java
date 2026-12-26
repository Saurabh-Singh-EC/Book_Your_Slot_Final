package com.tdd.bookyourslot.integration;

import com.tdd.bookyourslot.integration.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Lists come in pages (default 20, at most 100), in their fixed order, as Spring Data's JSON. Uses notifications. */
class PagingIntegrationTest extends AbstractIntegrationTest {

    private static final int NOTIFICATIONS = 25;

    private String token;

    @BeforeEach
    void userWith25Notifications() throws Exception {
        String email = uniqueEmail();
        token = registerAndLogin(email);
        Integer userId = jdbcTemplate.queryForObject("select id from user_info where email = ?", Integer.class, email);
        LocalDateTime start = LocalDateTime.of(2030, 1, 1, 12, 0);
        for (int n = 1; n <= NOTIFICATIONS; n++) {
            // The first 5 are read, the rest unread; notification n is n minutes newer than the first.
            jdbcTemplate.update("insert into notification (created_at, message, read_at, type, fk_user_id) values (?, ?, ?, 'SHOW_CANCELLED', ?)",
                    start.plusMinutes(n), "Notice " + n, n <= 5 ? start : null, userId);
        }
    }

    @Test
    void theFirstPageHas20ItemsAndTellsHowManyThereAre() throws Exception {
        JsonNode body = notifications("");

        assertThat(body.at("/notifications/content")).hasSize(20);
        assertThat(body.at("/notifications/page").toString())
                .isEqualTo("{\"size\":20,\"number\":0,\"totalElements\":25,\"totalPages\":2}");
        // Unread counts all of them, not only this page.
        assertThat(body.path("unreadCount").asInt()).isEqualTo(20);
    }

    @Test
    void pagesFollowTheListsOrderWithoutGapsOrRepeats() throws Exception {
        List<String> messages = new ArrayList<>();
        for (int page = 0; page < 3; page++) {
            notifications("?size=10&page=" + page).at("/notifications/content").forEach(n -> messages.add(n.path("message").asString()));
        }

        List<String> newestFirst = new ArrayList<>();
        for (int n = NOTIFICATIONS; n >= 1; n--) {
            newestFirst.add("Notice " + n);
        }
        assertThat(messages).isEqualTo(newestFirst);
    }

    @Test
    void aPageSizeAbove100IsCapped() throws Exception {
        assertThat(notifications("?size=5000").at("/notifications/page/size").asInt()).isEqualTo(100);
    }

    @Test
    void aClientCannotChangeTheOrder() throws Exception {
        assertThat(notifications("?sort=message,asc").at("/notifications/content/0/message").asString()).isEqualTo("Notice 25");
    }

    @Test
    void aPageAfterTheLastIsEmpty() throws Exception {
        JsonNode body = notifications("?page=5");

        assertThat(body.at("/notifications/content")).isEmpty();
        assertThat(body.at("/notifications/page/totalElements").asInt()).isEqualTo(NOTIFICATIONS);
    }

    private JsonNode notifications(String query) throws Exception {
        return getUrl(token, "/api/v1/notifications" + query).assertStatus(200).json();
    }
}
