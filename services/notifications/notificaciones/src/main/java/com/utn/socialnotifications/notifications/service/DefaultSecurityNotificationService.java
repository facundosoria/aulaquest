package com.utn.socialnotifications.notifications.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.dto.PasswordChangedEvent;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service generating and persisting security in-app notifications and outbox events atomically.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class DefaultSecurityNotificationService implements SecurityNotificationService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(DefaultSecurityNotificationService.class);

    /** Event type for password changed security notifications. */
    private static final String EVENT_TYPE = "PASSWORD_CHANGED";

    /** Aggregate type for security-related events. */
    private static final String AGGREGATE_TYPE = "user_security";

    /** Canonical notifications topic from the event contract. */
    private static final String DESTINATION_TOPIC = "notifications.events";

    /** Producer identifier for event envelopes. */
    private static final String PRODUCER = "tema-11-social-notifications";

    /** Timezone for formatting notification dates. */
    private static final ZoneId ZONE_ID = ZoneId.of("America/Argentina/Buenos_Aires");

    /** Date formatter. */
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZONE_ID);

    /** Time formatter. */
    private static final DateTimeFormatter TIME_FORMATTER =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZONE_ID);

    /** Catalog-backed template engine. */
    private final NotificationTemplateEngine templateEngine;

    /** Notification repository. */
    private final NotificationRepository notificationRepository;

    /** Outbox event repository. */
    private final OutboxEventRepository outboxEventRepository;

    /** In-app notification delivery channel. */
    private final InAppChannel inAppChannel;

    /** JSON object mapper. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs the service with required dependencies.
     *
     * @param engine engine for resolving approved notification templates.
     * @param notifications repository for notifications.
     * @param outboxEvents repository for outbox events.
     * @param inApp delivery channel for in-app notifications.
     * @param mapper JSON mapper.
     */
    public DefaultSecurityNotificationService(final NotificationTemplateEngine engine,
                                              final NotificationRepository notifications,
                                              final OutboxEventRepository outboxEvents,
                                              final InAppChannel inApp,
                                              final ObjectMapper mapper) {
        this.templateEngine = Objects.requireNonNull(engine, "templateEngine must not be null");
        this.notificationRepository = Objects.requireNonNull(notifications, "notifications must not be null");
        this.outboxEventRepository = Objects.requireNonNull(outboxEvents, "outboxEvents must not be null");
        this.inAppChannel = Objects.requireNonNull(inApp, "inApp must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * {@inheritDoc}
     * <p>
     * This class is non-final to allow Spring CGLIB proxy creation for
     * {@code @Transactional} support. It is not designed for manual extension.
     * </p>
     */
    @Override
    @Transactional
    public void processPasswordChange(final PasswordChangedEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("PasswordChangedEvent must not be null");
        }

        final UUID eventId = UUID.randomUUID();
        final String formattedDate = DATE_FORMATTER.format(event.changedAt());
        final String formattedTime = TIME_FORMATTER.format(event.changedAt());

        Map<String, Object> variables = Map.of("date", formattedDate, "time", formattedTime);
        RenderedNotification rendered = templateEngine.render(EVENT_TYPE, variables);
        String title = rendered.templateFound() ? rendered.title() : EVENT_TYPE;
        String body = rendered.templateFound()
                ? rendered.body()
                : "Seguridad: tu contraseña fue modificada el " + formattedDate + " a las " + formattedTime + ".";

        final Notification notification = Notification.forOwner(
                UUID.randomUUID(),
                eventId,
                EVENT_TYPE,
                new NotificationOwner(event.studentId(), event.organizationId()),
                new NotificationContent(title, body, null),
                Instant.now()
        );

        notificationRepository.save(notification);
        inAppChannel.send(notification);

        final EventEnvelope<Map<String, Object>> envelope = new EventEnvelope<>(
                eventId,
                EVENT_TYPE,
                1,
                event.changedAt(),
                PRODUCER,
                event.organizationId(),
                Map.of(
                        "student_id", event.studentId().toString(),
                        "message", body
                )
        );

        final String serializedPayload;
        try {
            serializedPayload = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox event envelope", ex);
        }

        final OutboxEvent outboxEvent = new OutboxEvent(
                eventId,
                EVENT_TYPE,
                AGGREGATE_TYPE,
                event.studentId(),
                DESTINATION_TOPIC,
                serializedPayload,
                Instant.now()
        );

        outboxEventRepository.save(outboxEvent);

        LOGGER.info("Successfully generated security notification and outbox event for student {}",
                event.studentId());
    }
}
