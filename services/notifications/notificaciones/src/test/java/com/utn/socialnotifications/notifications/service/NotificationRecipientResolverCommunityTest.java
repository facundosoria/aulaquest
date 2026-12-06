package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.common.security.OrganizationContext;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationRecipientResolverCommunityTest {

    private static final String PRODUCER = "tema-08-community-service";
    private static final UUID RECIPIENT = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID OTHER_USER = UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030");
    private static final UUID ADMIN = UUID.fromString("11111111-2222-4333-8444-555555555555");

    private final NotificationRecipientResolver resolver =
            new NotificationRecipientResolver(Organizations.acceptingDirectory());

    private static final List<String> COMMUNITY_EVENTS = List.of(
            "COMMUNITY_ANSWER_RECEIVED",
            "COMMUNITY_COMMENT_RECEIVED",
            "COMMUNITY_ANSWER_ACCEPTED",
            "COMMUNITY_CONTENT_MODERATED",
            "COMMUNITY_AGENT_REPLY_READY",
            "COMMUNITY_REPORTS_PENDING_REMINDER",
            "COMMUNITY_TEACHER_VALIDATION_CHANGED",
            "COMMUNITY_REPORT_REVIEWED",
            "COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED",
            "COMMUNITY_CONTENT_EDITED",
            "COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED",
            "COMMUNITY_REPORT_CREATED");

    @Test
    void communityEventsNotifyOnlyTheRecipientUser() {
        for (String eventType : COMMUNITY_EVENTS) {
            assertEquals(RecipientPolicy.RECIPIENT_USER, RecipientPolicy.forEventType(eventType), eventType);

            List<UUID> recipients = resolver.resolve(EventEnvelope.create(eventType, PRODUCER, Organizations.ORG_A, Map.of(
                    "recipient_user_id", RECIPIENT.toString(),
                    "actor_user_id", OTHER_USER.toString(),
                    "student_id", OTHER_USER.toString(),
                    "docente_id", OTHER_USER.toString())));

            assertEquals(List.of(RECIPIENT), recipients, eventType);
        }
    }

    @Test
    void missingRecipientUserResolvesNobody() {
        List<UUID> recipients = resolver.resolve(EventEnvelope.create("COMMUNITY_ANSWER_RECEIVED", PRODUCER, Organizations.ORG_A, Map.of("student_id", OTHER_USER.toString())));

        assertTrue(recipients.isEmpty());
    }

    @Test
    void invalidRecipientUserResolvesNobody() {
        List<UUID> recipients = resolver.resolve(EventEnvelope.create("COMMUNITY_COMMENT_RECEIVED", PRODUCER, Organizations.ORG_A, Map.of("recipient_user_id", "not-a-uuid")));

        assertTrue(recipients.isEmpty());
    }

    @Test
    void otherEventsKeepTheirPolicyAndIgnoreRecipientUser() {
        assertEquals(RecipientPolicy.STUDENT, RecipientPolicy.forEventType("SOME_UNKNOWN_EVENT"));
        assertFalse(RecipientPolicy.STUDENT.notifiesRecipientUser());
        assertFalse(RecipientPolicy.ADMINS.notifiesRecipientUser());

        List<UUID> recipients = resolver.resolve(EventEnvelope.create("EXPORT_READY", PRODUCER, Organizations.ORG_A, Map.of(
                "student_id", OTHER_USER.toString(),
                "recipient_user_id", RECIPIENT.toString())));

        assertEquals(List.of(OTHER_USER), recipients);
    }
}
