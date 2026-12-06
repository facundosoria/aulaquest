package com.utn.socialnotifications.notifications.listener;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes MODERATION_INCIDENT_CREATED events from chat.events and alerts teachers and admins on HIGH severity.
 */
@Component
@Profile("kafka")
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class ModerationIncidentAlertListener {

    /** Group ID specified by the moderation contract for notification alerts. */
    public static final String GROUP_ID = "tpi-notifications-moderation-incidents";

    /** Event type to handle. */
    public static final String EVENT_TYPE = "MODERATION_INCIDENT_CREATED";

    /** Severity level that triggers teacher and admin notifications. */
    public static final String HIGH_SEVERITY = "HIGH";

    /** Default title when rendering high severity incident alerts. */
    private static final String DEFAULT_TITLE = "Alerta de moderación: mensaje de alta gravedad";

    /** Default body when rendering high severity incident alerts. */
    private static final String DEFAULT_BODY = "Se ha detectado un mensaje con gravedad ALTA. Revisa el incidente de moderación.";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ModerationIncidentAlertListener.class);

    /** JSON object mapper. */
    private final ObjectMapper objectMapper;

    /** Repository for idempotency deduplication. */
    private final ProcessedEventRepository processedEventRepository;

    /** Repository for notifications. */
    private final NotificationRepository notificationRepository;

    /** In-app notification delivery channel. */
    private final InAppChannel inAppChannel;


    /** Chat course projection: owner organization and members of each course. */
    private final CourseProjectionService courseProjection;

    /**
     * Constructs the listener with required dependencies.
     *
     * @param mapper JSON object mapper.
     * @param processedRepo idempotency repository.
     * @param notifRepo notification repository.
     * @param channel in-app notification channel.
     * @param courses chat course projection: organization and members of each course.
     */
    @Autowired
    public ModerationIncidentAlertListener(
            final ObjectMapper mapper,
            final ProcessedEventRepository processedRepo,
            final NotificationRepository notifRepo,
            final InAppChannel channel,
            final CourseProjectionService courses) {
        this.objectMapper = Objects.requireNonNull(mapper);
        this.processedEventRepository = Objects.requireNonNull(processedRepo);
        this.notificationRepository = Objects.requireNonNull(notifRepo);
        this.inAppChannel = Objects.requireNonNull(channel);
        this.courseProjection = Objects.requireNonNull(courses);
    }

    /**
     * Consumes chat events from the chat.events topic.
     *
     * @param rawPayload raw JSON string.
     */
    @Transactional
    @KafkaListener(topics = "${app.kafka.topics.chat-events:chat.events}",
            groupId = "${app.kafka.consumer.notifications.moderation-incidents-group:tpi-notifications-moderation-incidents}")
    public void onChatEvent(final String rawPayload) {
        if (rawPayload == null || rawPayload.isBlank()) {
            return;
        }

        try {
            final JsonNode root = objectMapper.readTree(rawPayload);
            final String eventType = extractString(root, "event_type", "eventType");
            if (!EVENT_TYPE.equals(eventType)) {
                return;
            }

            final UUID eventId = extractUuid(root, "event_id", "eventId");
            if (eventId != null && processedEventRepository.existsById(eventId)) {
                LOGGER.debug("Skipping already processed moderation event {}", eventId);
                return;
            }

            final JsonNode payload = root.get("payload");
            if (payload == null || !payload.isObject()) {
                LOGGER.warn("Missing or invalid payload in event {}", eventId);
                return;
            }

            final String severity = extractString(payload, "severity");
            if (!HIGH_SEVERITY.equalsIgnoreCase(severity)) {
                LOGGER.debug("Ignoring moderation incident event with non-HIGH severity: {}", severity);
                return;
            }

            final UUID incidentId = extractUuid(payload, "incident_id", "incidentId");
            final UUID courseId = extractUuid(payload, "course_id", "courseId");
            final UUID senderId = extractUuid(payload, "sender_id", "senderId");

            final UUID organizationId = organizationOf(root, courseId);
            if (organizationId == null) {
                return;
            }
            dispatchAlerts(new IncidentAlert(eventId, incidentId, courseId, senderId), organizationId);

            if (eventId != null) {
                processedEventRepository.save(new ProcessedEvent(eventId, Instant.now(), GROUP_ID));
            }
        } catch (final IOException ex) {
            LOGGER.warn("Failed to parse JSON for moderation incident alert: {}", ex.getMessage());
        }
    }

    /**
     * Organization an incident alert belongs to: the one on the envelope, which is required. A course
     * owned by an organization other than the envelope's is a forged event: dropped.
     *
     * @param root event envelope.
     * @param courseId course of the incident, possibly null.
     * @return the organization, or null when the event must be dropped.
     * @throws com.utn.socialnotifications.common.security.MissingEventOrganizationException when the
     *     envelope carries no organization; the event goes straight to the dead-letter topic.
     */
    private UUID organizationOf(final JsonNode root, final UUID courseId) {
        final UUID declared = EventOrganization.require(extractUuid(root, "organization_id", "organizationId"));
        final UUID owner = courseId == null ? null : courseProjection.ownerOf(courseId).orElse(null);
        if (owner != null && !declared.equals(owner)) {
            LOGGER.warn("Dropping moderation incident event: organization {} does not own course {}",
                    declared, courseId);
            return null;
        }
        return declared;
    }

    /**
     * Teachers of the course.
     *
     * @param courseId course of the incident, possibly null.
     * @return the recipients, before removing the author.
     */
    private Set<UUID> recipientsOf(final UUID courseId) {
        final Set<UUID> recipients = new LinkedHashSet<>();
        if (courseId != null) {
            courseProjection.activeMembers(courseId).stream()
                    .filter(member -> member.getRole() == ParticipantRole.PROFESSOR)
                    .forEach(member -> recipients.add(member.getUserId()));
        }
        return recipients;
    }

    private void dispatchAlerts(final IncidentAlert alert, final UUID organizationId) {
        final UUID eventId = alert.eventId();
        final UUID incidentId = alert.incidentId();
        final UUID courseId = alert.courseId();
        final UUID senderId = alert.senderId();
        final Set<UUID> recipients = recipientsOf(courseId);
        if (senderId != null) {
            recipients.remove(senderId);
        }

        if (recipients.isEmpty()) {
            LOGGER.warn("No recipients found for HIGH severity incident {} on course {}", incidentId, courseId);
            return;
        }

        final String targetUrl = incidentId != null ? "/chat/incidents/" + incidentId : null;
        final String metadataJson;
        try {
            metadataJson = objectMapper.writeValueAsString(Map.of(
                    "incident_id", incidentId != null ? incidentId.toString() : "",
                    "targetUrl", targetUrl != null ? targetUrl : ""
            ));
        } catch (final IOException e) {
            LOGGER.error("Failed to serialize metadata for incident alert", e);
            return;
        }

        final NotificationContent content = new NotificationContent(DEFAULT_TITLE, DEFAULT_BODY, metadataJson);

        recipients.forEach(recipientId ->
                dispatchSingleAlert(new NotificationOwner(recipientId, organizationId), eventId, content));

        LOGGER.info("Dispatched HIGH severity incident alerts to {} recipients for incident {}",
                recipients.size(), incidentId);
    }

    /**
     * Dispatches an individual notification alert to a single recipient.
     *
     * @param owner recipient and owning organization.
     * @param eventId event identifier for deduplication.
     * @param content notification content payload.
     */
    private void dispatchSingleAlert(
            final NotificationOwner owner,
            final UUID eventId,
            final NotificationContent content) {
        final Notification notification = Notification.forOwner(
                eventId != null ? eventId : UUID.randomUUID(), EVENT_TYPE, owner, content);

        final Notification saved = notificationRepository.save(notification);
        inAppChannel.send(saved);
    }

    private static String extractString(final JsonNode node, final String... fieldNames) {
        for (String field : fieldNames) {
            final JsonNode target = node.get(field);
            if (target != null && !target.isNull()) {
                return target.asText();
            }
        }
        return null;
    }

    private static UUID extractUuid(final JsonNode node, final String... fieldNames) {
        final String text = extractString(node, fieldNames);
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Facts of the incident event an alert is raised for.
     *
     * @param eventId event identifier.
     * @param incidentId incident identifier.
     * @param courseId course of the incident, possibly null.
     * @param senderId author of the blocked message, never alerted.
     */
    private record IncidentAlert(UUID eventId, UUID incidentId, UUID courseId, UUID senderId) {
    }
}
