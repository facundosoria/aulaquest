package com.utn.socialnotifications.notifications.useraccount;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationClassifierTest {

    private final UUID userId = UUID.randomUUID();

    @Test
    void classifyReturnsSystemOnNull() {
        assertEquals(NotificationCategory.SYSTEM, NotificationClassifier.classify(null));
    }

    @Test
    void classifyIdentifiesChallengesCategory() {
        UserNotification fromFactory = UserNotification.forChallengePublishScoped(
                UUID.randomUUID(), new NotificationOwner(userId, Organizations.ORG_A), "Nuevo Desafío", "Detalle del desafío", "/desafios/1",
                Instant.now(), new UserNotification.ChallengePublishContext(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        assertEquals(NotificationCategory.CHALLENGES, NotificationClassifier.classify(fromFactory));

        UserNotification fromType = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Título", "Cuerpo", false, Instant.now(), "/target");
        fromType.setNotificationType("CHALLENGE_COMPLETED");
        assertEquals(NotificationCategory.CHALLENGES, NotificationClassifier.classify(fromType));

        UserNotification fromRanking = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Título", "Cuerpo", false, Instant.now(), "/target");
        fromRanking.setNotificationType("RANKING_PERCENTILE_REACHED");
        assertEquals(NotificationCategory.CHALLENGES, NotificationClassifier.classify(fromRanking));
    }

    @Test
    void classifyIdentifiesMarketCategory() {
        UserNotification fromFactory = UserNotification.forMarketNotificationScoped(
                UUID.randomUUID(), new NotificationOwner(userId, Organizations.ORG_A), "Subasta", "Has ganado la subasta", "/market",
                Instant.now(), new UserNotification.MarketContext("TRADE_ITEM_SOLD", "item-123", Instant.now().plusSeconds(3600)));

        assertEquals(NotificationCategory.MARKET, NotificationClassifier.classify(fromFactory));

        UserNotification fromOutbid = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Puja superada", "Cuerpo", false, Instant.now(), "/market");
        fromOutbid.setNotificationType("TRADE_OUTBID");
        assertEquals(NotificationCategory.MARKET, NotificationClassifier.classify(fromOutbid));

        UserNotification fromNewTrade = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Nuevo ítem", "Cuerpo", false, Instant.now(), "/market");
        fromNewTrade.setNotificationType("NEW_TRADE_AVAILABLE");
        assertEquals(NotificationCategory.MARKET, NotificationClassifier.classify(fromNewTrade));
    }

    @Test
    void classifyIdentifiesChatCategory() {
        UserNotification fromUrl = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Nuevo mensaje", "Mensaje en canal", false, Instant.now(), "/chat/course-123");

        assertEquals(NotificationCategory.CHAT, NotificationClassifier.classify(fromUrl));

        UserNotification fromType = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Mensaje", "Cuerpo", false, Instant.now(), "/app");
        fromType.setNotificationType("CHAT_MESSAGE_SENT");
        assertEquals(NotificationCategory.CHAT, NotificationClassifier.classify(fromType));
    }

    @Test
    void gradeWordingAndGradeTypesStayOutOfTheRemovedCategory() {
        UserNotification fromType = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Publicación", "Cuerpo genérico", false, Instant.now(), "/target");
        fromType.setNotificationType("GRADE_POSTED");
        assertEquals(NotificationCategory.SYSTEM, NotificationClassifier.classify(fromType));

        UserNotification fromEvaluation = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Publicación", "Cuerpo genérico", false, Instant.now(), "/target");
        fromEvaluation.setNotificationType("EVALUATION_PUBLISHED");
        assertEquals(NotificationCategory.SYSTEM, NotificationClassifier.classify(fromEvaluation));

        UserNotification fromTitle = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Tu nota del parcial está disponible", "Revisá el aula", false, Instant.now(), "/target");
        assertEquals(NotificationCategory.SYSTEM, NotificationClassifier.classify(fromTitle));

        UserNotification fromBody = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Resultado", "Se cargó tu calificación final", false, Instant.now(), "/target");
        assertEquals(NotificationCategory.SYSTEM, NotificationClassifier.classify(fromBody));
    }

    @Test
    void classifyIdentifiesAlertsCategory() {
        UserNotification fromAction = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Riesgo de regularidad", "Tenés 3 inasistencias", false, Instant.now(), "/target");
        fromAction.setActionType("CONFIRM_TUTORING");
        assertEquals(NotificationCategory.ALERTS, NotificationClassifier.classify(fromAction));

        UserNotification fromType = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Alerta", "Cuerpo", false, Instant.now(), "/target");
        fromType.setNotificationType("STUDENT_AT_HIGH_RISK");
        assertEquals(NotificationCategory.ALERTS, NotificationClassifier.classify(fromType));

        UserNotification fromInactivity = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Inactividad", "Cuerpo", false, Instant.now(), "/target");
        fromInactivity.setNotificationType("STUDENT_INACTIVITY");
        assertEquals(NotificationCategory.ALERTS, NotificationClassifier.classify(fromInactivity));
    }

    @Test
    void classifyFallsBackToSystemOnGenericNotification() {
        UserNotification generic = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Aviso General", "Mantenimiento programado de la plataforma",
                false, Instant.now(), "/info");
        generic.setNotificationType("SYSTEM_MAINTENANCE");

        assertEquals(NotificationCategory.SYSTEM, NotificationClassifier.classify(generic));
    }

    @Test
    void communityTypesGetTheCommunityCategory() {
        UserNotification answer = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Nueva respuesta", "Cuerpo", false, Instant.now(), "/chat/x");
        answer.setNotificationType("COMMUNITY_ANSWER_RECEIVED");
        assertEquals(NotificationCategory.COMMUNITY, NotificationClassifier.classify(answer));

        UserNotification reminder = NotificationFixtures.userNotification(
                UUID.randomUUID(), userId, "Reportes pendientes", "Cuerpo", false, Instant.now(), "/community");
        reminder.setNotificationType("COMMUNITY_REPORTS_PENDING_REMINDER");
        assertEquals(NotificationCategory.COMMUNITY, NotificationClassifier.classify(reminder));
    }
}
