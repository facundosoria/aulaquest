package com.utn.socialnotifications.notifications.filter;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.notifications.dto.UserNotificationDTO;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The category a notice is shown under and the category filter agree, against the real catalog of
 * the Flyway chain: every notice counted and labelled under a tab is listed when that tab is picked.
 */
@SuppressWarnings("PMD.CommentSize")
class NotificationCategoryFilterPostgresIntegrationTest extends ChatPostgresIntegrationTest {

    /** One type of every catalog category, plus one nobody mapped. */
    private static final List<String> TYPES = List.of(
            "COMMUNITY_ANSWER_RECEIVED", "CHAT_MESSAGE_REQUEST", "EXTERNAL_GROUP_INVITATION",
            "TERMS_VERSION_PUBLISHED", "UNMAPPED_TYPE_FOR_TEST");

    private final UUID user = UUID.randomUUID();

    @Autowired
    private UserNotificationRepository notifications;

    @Autowired
    private UserNotificationService service;

    @Autowired
    private NotificationCategorySummaryService summaries;

    @Autowired
    private NotificationFilterParser parser;

    @Autowired
    private JdbcTemplate jdbc;

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM user_notifications WHERE user_id = ?", user);
    }

    @Test
    void everyNoticeShownUnderATabIsListedWhenThatTabIsPicked() {
        for (String type : TYPES) {
            notifications.save(UserNotification.forEventScoped(UUID.randomUUID(), new NotificationOwner(user, Organizations.ORG_A), type, "cuerpo", null,
                    Instant.now(), type));
        }
        List<UserNotificationDTO> all = service.listRecent(user, Organizations.ORG_A, 0, 50, parser.parse(null, false, null, null, null))
                .items();
        Map<String, List<String>> shownUnder = all.stream().collect(Collectors.groupingBy(
                UserNotificationDTO::category, Collectors.mapping(UserNotificationDTO::notificationType,
                        Collectors.toList())));

        for (CategorySummary tab : summaries.summarize(user, Organizations.ORG_A)) {
            List<String> listed = service.listRecent(user, Organizations.ORG_A, 0, 50,
                            parser.parse(List.of(tab.code()), false, null, null, null))
                    .items().stream().map(UserNotificationDTO::notificationType).toList();
            assertThat(listed).as("tab %s", tab.code())
                    .containsExactlyInAnyOrderElementsOf(shownUnder.get(tab.code()))
                    .hasSize((int) tab.total());
        }
    }
}
