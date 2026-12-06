package com.utn.socialnotifications.notifications.listener;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.dto.ChallengePublishedPayload;
import com.utn.socialnotifications.notifications.service.ChallengePublishNotificationService;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Kafka consumers for domain events that become in-app notifications.
 *
 * <p>Each topic has a String listener. The deserializer delivers raw JSON and this class
 * parses it. An {@link EventEnvelope} overload runs the same dispatch when the caller
 * already has the envelope. Email requests on {@code notifications.events} are acknowledged
 * here and handled by the mail consumer.</p>
 *
 * <p>{@code CHALLENGE_PUBLISHED} stays on {@code challenges.events}. A second consumer on that
 * topic would split the partitions.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public final class SystemEventsListener {

    /** Prefix of transactional email requests. The mail consumer owns those event types. */
    private static final String MAIL_EVENT_PREFIX = "EMAIL_";

    /**
     * Event types accepted from notifications.events. Data retention alerts go to the admins.
     * A manual notice from the backoffice (Tema 12, HU24) goes to the student in student_id.
     * Manual correction deadlines (G04, theoretical challenges) go to the professor in
     * recipient_user_id. AI mode-per-function notices (ADR-032) also go to recipient_user_id.
     */
    private static final Set<String> SYSTEM_NOTIFICATIONS_ALLOWED_TYPES = Set.of(
            "ACADEMIC_DATA_EXPIRING",
            "STUDENT_AT_HIGH_RISK",
            "EXPORT_READY",
            "DATA_RETENTION_EXPIRING",
            "PREAVISO_90D_CONSERVACION",
            "VENCIMIENTO_5A_CONSERVACION",
            "DRAFT_COURSE_CALIBRATION_MISSING",
            "MANUAL_STUDENT_NOTICE_REQUESTED",
            "MANUAL_CORRECTION_DUE_SOON",
            "MANUAL_CORRECTION_HANDED_TO_AI",
            "MANUAL_CORRECTION_WITHOUT_SUGGESTION",
            "STUDENT_ABSENCE_ALERT",
            "INTEGRITY_REVIEW_REQUESTED",
            "AI_TEACHER_KEY_SUSPENDED",
            "AI_TEACHER_KEY_NO_BALANCE",
            "AI_TEACHER_KEY_REPLACED",
            "AI_TEACHER_KEY_AUTO_DEACTIVATED",
            "AI_FALLBACK_USED",
            "AI_FALLBACK_CAP_REACHED",
            "AI_FUNCTION_MODE_CHANGE_SCHEDULED",
            "AI_FUNCTION_MODE_CHANGED",
            "AI_FUNCTION_RETURNED_TO_ORGANIZATION",
            "AI_GRADING_MOVED_TO_MANUAL"
    );

    /** Challenge types. {@code CHALLENGE_PUBLISHED} is dispatched separately. */
    private static final Set<String> CHALLENGES_ALLOWED_TYPES = Set.of(
            "CHALLENGE_COMPLETED",
            "RANKING_PERCENTILE_REACHED",
            "PRACTICAL_RETEST_FINISHED"
    );

    /**
     * AI governance alerts for the docente and the admins.
     * Recalibration breaches are not listed: the governance dispatcher owns that bell.
     */
    private static final Set<String> MODERATION_ALLOWED_TYPES = Set.of("AI_GOVERNANCE_ALERT");

    /**
     * Course lifecycle types the courses domain really publishes.
     *
     * <p>Tema 02 emits COURSE_COHORT_ACTIVATED, STUDENT_ENROLLED and PROFESSOR_ASSIGNED. The
     * previously listed COURSE_CREATED and COURSE_ARCHIVED are emitted by nobody, so they were
     * dropped: a name no producer publishes only makes the allowlist look wider than it is.
     * COURSE_COHORT_ARCHIVED is declared in their contract but has no producer yet.
     */
    private static final Set<String> COURSES_ALLOWED_TYPES = Set.of("COURSE_COHORT_ACTIVATED");

    /** Event type of a published desafío. */
    private static final String CHALLENGE_PUBLISHED = "CHALLENGE_PUBLISHED";

    /** Typed envelope of a published desafío. */
    private static final TypeReference<EventEnvelope<ChallengePublishedPayload>> PUBLISHED_TYPE =
            new TypeReference<>() {
            };

    /** Notification use cases for catalog-backed events. */
    private final NotificationService notificationService;

    /** Fan-out of a published desafío. */
    private final ChallengePublishNotificationService challengePublishNotificationService;

    /** JSON mapper shared with the rest of the application. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the listener.
     *
     * @param service notification service.
     * @param challengePublishService fan-out of {@code CHALLENGE_PUBLISHED}.
     * @param mapper JSON mapper.
     */
    public SystemEventsListener(final NotificationService service,
                                final ChallengePublishNotificationService challengePublishService,
                                final ObjectMapper mapper) {
        this.notificationService = service;
        this.challengePublishNotificationService = challengePublishService;
        this.objectMapper = mapper;
    }

    /**
     * Consumes challenge events from a raw JSON payload.
     *
     * @param payload JSON EventEnvelope.
     * @param acknowledgment Kafka manual ACK.
     */
    @KafkaListener(topics = "${app.kafka.topics.challenges-results}",
            groupId = "${app.kafka.consumer.system.challenges-group:tpi-notifications-system-challenges}")
    public void onChallengeResults(final String payload, final Acknowledgment acknowledgment) {
        if (isChallengePublished(payload)) {
            challengePublishNotificationService.process(readPublished(payload), acknowledgment);
            return;
        }
        notificationService.processEvent(payload, acknowledgment, CHALLENGES_ALLOWED_TYPES);
    }

    /**
     * Consumes an already deserialized challenge event.
     *
     * @param event deserialized envelope.
     * @param acknowledgment Kafka manual ACK.
     */
    public void onChallengeResults(final EventEnvelope<?> event, final Acknowledgment acknowledgment) {
        if (CHALLENGE_PUBLISHED.equals(event.eventType())) {
            challengePublishNotificationService.process(publishedFrom(event), acknowledgment);
            return;
        }
        notificationService.processEvent(event, acknowledgment, CHALLENGES_ALLOWED_TYPES);
    }

    /**
     * Consumes in-app notifications from {@code notifications.events}.
     *
     * @param payload JSON EventEnvelope.
     * @param acknowledgment Kafka manual ACK.
     */
    @KafkaListener(
            topics = "${app.kafka.topics.system-notifications}",
            groupId = "${app.kafka.consumer.system.notifications-group:tpi-notifications-system-notifications}")
    public void onSystemNotifications(final String payload, final Acknowledgment acknowledgment) {
        if (isMailRequest(payload)) {
            acknowledgment.acknowledge();
            return;
        }
        notificationService.processEvent(payload, acknowledgment, SYSTEM_NOTIFICATIONS_ALLOWED_TYPES);
    }

    /**
     * Consumes an already deserialized system notification event.
     *
     * @param event deserialized envelope.
     * @param acknowledgment Kafka manual ACK.
     */
    public void onSystemNotifications(final EventEnvelope<?> event, final Acknowledgment acknowledgment) {
        if (event.eventType() != null && event.eventType().startsWith(MAIL_EVENT_PREFIX)) {
            acknowledgment.acknowledge();
            return;
        }
        notificationService.processEvent(event, acknowledgment, SYSTEM_NOTIFICATIONS_ALLOWED_TYPES);
    }

    /**
     * Consumes AI governance events from {@code llm.events}.
     *
     * @param payload JSON EventEnvelope.
     * @param acknowledgment Kafka manual ACK.
     */
    @KafkaListener(
            topics = "${app.kafka.topics.system-moderation}",
            groupId = "${app.kafka.consumer.system.moderation-group:tpi-notifications-system-moderation}")
    public void onSystemModeration(final String payload, final Acknowledgment acknowledgment) {
        notificationService.processEvent(payload, acknowledgment, MODERATION_ALLOWED_TYPES);
    }

    /**
     * Consumes an already deserialized AI governance event.
     *
     * @param event deserialized envelope.
     * @param acknowledgment Kafka manual ACK.
     */
    public void onSystemModeration(final EventEnvelope<?> event, final Acknowledgment acknowledgment) {
        notificationService.processEvent(event, acknowledgment, MODERATION_ALLOWED_TYPES);
    }

    /**
     * Consumes course lifecycle events from {@code courses.events}.
     *
     * @param payload JSON EventEnvelope.
     * @param acknowledgment Kafka manual ACK.
     */
    @KafkaListener(
            topics = "${app.kafka.topics.courses-lifecycle}",
            groupId = "${app.kafka.consumer.system.courses-group:tpi-notifications-system-courses}")
    public void onCoursesLifecycle(final String payload, final Acknowledgment acknowledgment) {
        notificationService.processEvent(payload, acknowledgment, COURSES_ALLOWED_TYPES);
    }

    /**
     * Consumes an already deserialized course lifecycle event.
     *
     * @param event deserialized envelope.
     * @param acknowledgment Kafka manual ACK.
     */
    public void onCoursesLifecycle(final EventEnvelope<?> event, final Acknowledgment acknowledgment) {
        notificationService.processEvent(event, acknowledgment, COURSES_ALLOWED_TYPES);
    }

    /**
     * Reads the event type without failing the generic challenge path on malformed JSON.
     *
     * @param payload raw JSON payload.
     * @return whether the payload is a {@code CHALLENGE_PUBLISHED} event.
     */
    private boolean isChallengePublished(final String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode eventType = root.get("event_type");
            return eventType != null && CHALLENGE_PUBLISHED.equals(eventType.asText());
        } catch (JacksonException exception) {
            return false;
        }
    }

    /**
     * Detects a transactional email request without failing the in-app path on malformed JSON.
     *
     * @param payload raw JSON payload.
     * @return whether {@code eventType} starts with {@code EMAIL_}.
     */
    private boolean isMailRequest(final String payload) {
        try {
            JsonNode root = objectMapper.readTree(payload);
            JsonNode eventType = root.get("event_type");
            return eventType != null && eventType.asText("").startsWith(MAIL_EVENT_PREFIX);
        } catch (JacksonException exception) {
            return false;
        }
    }

    /**
     * Deserializes a published-desafío envelope.
     *
     * @param payload raw JSON payload.
     * @return typed envelope.
     */
    private EventEnvelope<ChallengePublishedPayload> readPublished(final String payload) {
        try {
            return objectMapper.readValue(payload, PUBLISHED_TYPE);
        } catch (JacksonException exception) {
            throw new IllegalArgumentException("Could not deserialize CHALLENGE_PUBLISHED", exception);
        }
    }

    /**
     * Copies a wildcard envelope into the published-desafío payload type.
     *
     * @param event deserialized envelope whose type is {@code CHALLENGE_PUBLISHED}.
     * @return typed envelope.
     */
    private EventEnvelope<ChallengePublishedPayload> publishedFrom(final EventEnvelope<?> event) {
        ChallengePublishedPayload payload = objectMapper.convertValue(event.payload(), ChallengePublishedPayload.class);
        return new EventEnvelope<>(
                event.eventId(),
                event.eventType(),
                event.eventVersion(),
                event.timestamp(),
                event.producer(),
                event.organizationId(),
                payload);
    }
}
