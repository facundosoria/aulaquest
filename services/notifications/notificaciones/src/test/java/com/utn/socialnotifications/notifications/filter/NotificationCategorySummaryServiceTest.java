package com.utn.socialnotifications.notifications.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.category.cache.CategoryCatalogSnapshot;
import com.utn.socialnotifications.notifications.category.cache.CategoryView;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationCategorySummaryServiceTest {

    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);
    private final NotificationCategoryCatalog catalog = new NotificationCategoryCatalog();
    private final NotificationCategorySummaryService service =
            new NotificationCategorySummaryService(repository, catalog);
    private final UUID userId = UUID.randomUUID();

    @Test
    void groupsTypesIntoCategoriesInCatalogOrder() {
        catalog.refresh(new CategoryCatalogSnapshot(List.of(
                view("CHALLENGES", "Desafíos", 10, true, List.of("CHALLENGE_PUBLISHED")),
                view("CHAT", "Mensajes", 30, true, List.of("CHAT_MESSAGE_SENT", "APPEAL_RESOLUTION")),
                view("MARKET", "Mercado", 40, false, List.of("AUCTION_START")),
                view("OTHER", "Otros", 999, true, List.of()))));
        when(repository.countByType(userId, Organizations.ORG_A)).thenReturn(List.of(
                new NotificationTypeCount("APPEAL_RESOLUTION", 1, 0),
                new NotificationTypeCount("CHAT_MESSAGE_SENT", 4, 3),
                new NotificationTypeCount("AUCTION_START", 2, 2),
                new NotificationTypeCount(null, 1, 1),
                new NotificationTypeCount("CHALLENGE_PUBLISHED", 5, 1)));

        List<CategorySummary> summary = service.summarize(userId, Organizations.ORG_A);

        assertEquals(List.of(
                new CategorySummary("DESAFIOS", "Desafíos", 10, 5, 1),
                new CategorySummary("MENSAJES", "Mensajes", 30, 5, 3),
                new CategorySummary("SISTEMA", "Sistema", 999, 3, 3)), summary);
    }

    @Test
    void withoutACatalogEverythingIsOther() {
        when(repository.countByType(userId, Organizations.ORG_A)).thenReturn(List.of(
                new NotificationTypeCount("CHAT_MESSAGE_SENT", 2, 1)));

        assertEquals(List.of(new CategorySummary("SISTEMA", "Sistema", Integer.MAX_VALUE, 2, 1)),
                service.summarize(userId, Organizations.ORG_A));
    }

    @Test
    void alertsCategorySummarizesUnderAlertas() {
        catalog.refresh(new CategoryCatalogSnapshot(List.of(
                view("ALERTS", "Alertas", 25, true, List.of("STUDENT_AT_HIGH_RISK", "STUDENT_INACTIVITY")),
                view("COURSES", "Cursos", 20, true, List.of("COURSE_COHORT_ACTIVATED")))));
        when(repository.countByType(userId, Organizations.ORG_A)).thenReturn(List.of(
                new NotificationTypeCount("STUDENT_AT_HIGH_RISK", 3, 2),
                new NotificationTypeCount("COURSE_COHORT_ACTIVATED", 1, 1)));

        List<CategorySummary> summary = service.summarize(userId, Organizations.ORG_A);

        assertEquals(List.of(
                new CategorySummary("NOTAS", "Notas", 20, 1, 1),
                new CategorySummary("ALERTS", "Alertas", 25, 3, 2)), summary);
    }

    @Test
    void aUserWithoutNotificationsGetsAnEmptyList() {
        when(repository.countByType(userId, Organizations.ORG_A)).thenReturn(List.of());

        assertEquals(List.of(), service.summarize(userId, Organizations.ORG_A));
    }

    private static CategoryView view(final String code, final String label, final int order, final boolean active,
                                     final List<String> types) {
        return new CategoryView(code, label, order, active, "OTHER".equals(code), "system", Instant.EPOCH, types);
    }

    @Test
    void communityTypesSummarizeUnderComunidad() {
        catalog.refresh(new CategoryCatalogSnapshot(List.of(
                view("COMMUNITY", "Comunidad", 70, true,
                        List.of("COMMUNITY_ANSWER_RECEIVED", "COMMUNITY_COMMENT_RECEIVED")),
                view("SYSTEM", "Sistema", 60, true, List.of("EXPORT_READY")))));
        when(repository.countByType(userId, Organizations.ORG_A)).thenReturn(List.of(
                new NotificationTypeCount("COMMUNITY_ANSWER_RECEIVED", 2, 1),
                new NotificationTypeCount("COMMUNITY_COMMENT_RECEIVED", 3, 3),
                new NotificationTypeCount("EXPORT_READY", 1, 0)));

        List<CategorySummary> summary = service.summarize(userId, Organizations.ORG_A);

        assertEquals(List.of(
                new CategorySummary("SISTEMA", "Sistema", 60, 1, 0),
                new CategorySummary("COMUNIDAD", "Comunidad", 70, 5, 4)), summary);
    }
}
