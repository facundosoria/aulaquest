package com.utn.socialnotifications.notifications.service;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.config.KafkaConfig;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerGate;
import com.utn.socialnotifications.notifications.triggercatalog.routing.TriggerRoutingDecision;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists notifications and tracks unread items for the bell.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class NotificationService {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationService.class);

    /** Current supported event contract version. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Metric name for events discarded by the in-app channel. */
    private static final String DISCARDED_METRIC = "notifications.event.discarded";

    /** Discard reason for unsupported contract versions. */
    private static final String REASON_UNSUPPORTED_VERSION = "unsupported_version";

    /** Discard reason for event types outside the topic allowlist. */
    private static final String REASON_UNSUPPORTED_TYPE = "unsupported_type";

    /** Discard reason for event types known to be expected but never notified. */
    private static final String REASON_KNOWN_NON_NOTIFYING = "known_non_notifying";

    /**
     * Event types that are valid and expected on their topic but deliberately create no
     * notification. They are acknowledged quietly instead of raising the unsupported-type
     * warning. Add a type here only after confirming no producer expects a notification for it.
     */
    private static final Set<String> KNOWN_NON_NOTIFYING_EVENT_TYPES =
            Set.of("CHALLENGE_CORRECTED", "ATTEMPT_STATUS_CHANGED");

    /** Discard reason for payloads the event type cannot use. */
    private static final String REASON_UNSUPPORTED_PAYLOAD = "unsupported_payload";

    /** Ranking alert event type (HU2/8). */
    private static final String RANKING_EVENT_TYPE = "RANKING_PERCENTILE_REACHED";

    /** Ranking payload field carrying the percentile band. */
    private static final String PERCENTILE_FIELD = "percentile";

    /** Largest page of unread notifications a caller can ask for. */
    static final int MAX_UNREAD_PAGE_SIZE = 50;

    /** Percentile bands the ranking alert supports. */
    private static final Set<String> SUPPORTED_PERCENTILES = Set.of("P90", "P10");

    /** Notification persistence. */
    private final NotificationRepository notificationRepository;

    /** Atomically claims event identifiers to prevent duplicate processing. */
    private final ProcessedEventGuard processedEventGuard;

    /** In-app channel. */
    private final InAppChannel inAppChannel;

    /** JSON mapper. */
    private final ObjectMapper objectMapper;

    /** Metrics registry. */
    private final MeterRegistry meterRegistry;

    /** Trigger catalog gate for the notification pipeline (G02-T12, G02-T13). */
    private final TriggerGate triggerGate;

    /** Builds the notifications of an admitted event. */
    private final NotificationComposer notificationComposer;

    /**
     * Creates the notification service.
     *
     * @param notifications notification repository.
     * @param eventGuard idempotency guard for processed events.
     * @param inApp in-app channel.
     * @param mapper object mapper.
     * @param metrics metrics registry.
     * @param gate trigger catalog gate.
     * @param composer notification composer.
     */
    public NotificationService(final NotificationRepository notifications,
                               final ProcessedEventGuard eventGuard,
                               final InAppChannel inApp,
                               final ObjectMapper mapper,
                               final MeterRegistry metrics,
                               final TriggerGate gate,
                               final NotificationComposer composer) {
        this.notificationRepository = notifications;
        this.processedEventGuard = eventGuard;
        this.inAppChannel = inApp;
        this.objectMapper = mapper;
        this.meterRegistry = metrics;
        this.triggerGate = gate;
        this.notificationComposer = composer;
    }

    /**
     * Lists one page of unread notifications for one recipient in one organization, newest first.
     * The size is capped at {@value #MAX_UNREAD_PAGE_SIZE} and any requested sort is ignored.
     *
     * @param recipientId recipient identifier.
     * @param organizationId organization identifier.
     * @param pageable requested page number and size.
     * @return unread notification page.
     */
    public Page<Notification> listUnread(final UUID recipientId, final UUID organizationId,
                                         final Pageable pageable) {
        Pageable page = PageRequest.of(pageable.getPageNumber(),
                Math.min(pageable.getPageSize(), MAX_UNREAD_PAGE_SIZE));
        return notificationRepository.findByRecipientIdAndOrganizationIdAndReadIsFalseOrderByCreatedAtDesc(
                recipientId, organizationId, page);
    }

    /**
     * Lists recipient history within one organization.
     *
     * @param recipientId recipient identifier.
     * @param organizationId organization identifier.
     * @param pageable pagination parameters.
     * @return notification page.
     */
    public Page<Notification> listHistory(final UUID recipientId, final UUID organizationId,
                                          final Pageable pageable) {
        return notificationRepository.findByRecipientIdAndOrganizationIdOrderByCreatedAtDesc(
                recipientId, organizationId, pageable);
    }

    /**
     * Marks a notification as read only when it belongs to the recipient in the requested organization.
     *
     * @param notificationId notification identifier.
     * @param recipientId requesting recipient identifier.
     * @param organizationId caller's organization.
     */
    @Transactional
    public void markRead(final UUID notificationId, final UUID recipientId, final UUID organizationId) {
        notificationRepository.findByIdAndRecipientIdAndOrganizationId(notificationId, recipientId, organizationId)
                .ifPresent(Notification::markRead);
    }

    /**
     * Consumes a bus event once and creates an in-app notification for its recipient.
     *
     * @param payload JSON EventEnvelope.
     * @param acknowledgment Kafka manual ACK.
     * @param allowedEventTypes event types that may become in-app notifications for this topic.
     */
    @Transactional
    public void processEvent(final String payload, final Acknowledgment acknowledgment,
                             final Set<String> allowedEventTypes) {
        processEvent(readEnvelope(payload), acknowledgment, allowedEventTypes);
    }

    /**
     * Consumes an already deserialized bus event once and creates an in-app notification.
     *
     * <p>The upcoming Kafka contract delivers {@link EventEnvelope} directly. The String overload
     * parses and delegates here so both listener shapes share one path.</p>
     *
     * @param envelope deserialized event.
     * @param acknowledgment Kafka manual ACK.
     * @param allowedEventTypes event types that may become in-app notifications for this topic.
     */
    @Transactional
    public void processEvent(final EventEnvelope<?> envelope, final Acknowledgment acknowledgment,
                             final Set<String> allowedEventTypes) {
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_EVENT_VERSION) {
            LOGGER.warn("Rejecting event '{}' with unsupported or missing eventVersion {}; expected {}",
                    envelope.eventType(), envelope.eventVersion(), SUPPORTED_EVENT_VERSION);
            discard(REASON_UNSUPPORTED_VERSION);
            acknowledgment.acknowledge();
            return;
        }
        if (!allowedEventTypes.contains(envelope.eventType())) {
            if (KNOWN_NON_NOTIFYING_EVENT_TYPES.contains(envelope.eventType())) {
                LOGGER.debug("Ignoring known non-notifying event type '{}'", envelope.eventType());
                discard(REASON_KNOWN_NON_NOTIFYING);
            } else {
                LOGGER.warn("Ignoring unsupported notification event type '{}'", envelope.eventType());
                discard(REASON_UNSUPPORTED_TYPE);
            }
            acknowledgment.acknowledge();
            return;
        }
        if (!hasSupportedPercentile(envelope)) {
            LOGGER.warn("Ignoring {} eventId={}: percentile must be one of {}",
                    RANKING_EVENT_TYPE, envelope.eventId(), SUPPORTED_PERCENTILES);
            discard(REASON_UNSUPPORTED_PAYLOAD);
            acknowledgment.acknowledge();
            return;
        }
        Optional<TriggerRoutingDecision.Active> trigger = triggerGate.route(envelope);
        if (trigger.isEmpty()) {
            acknowledgment.acknowledge();
            return;
        }
        if (!processedEventGuard.claim(envelope.eventId(), KafkaConfig.GROUP_ID)) {
            acknowledgment.acknowledge();
            return;
        }
        List<Notification> notifications = notificationComposer.compose(envelope, trigger.get());
        if (notifications.isEmpty()) {
            LOGGER.warn("Skipping event eventId={} eventType={}: no recipient resolved for policy {}",
                    envelope.eventId(), envelope.eventType(), RecipientPolicy.forEventType(envelope.eventType()));
            acknowledgment.acknowledge();
            return;
        }
        for (Notification notification : notifications) {
            inAppChannel.send(notificationRepository.save(notification));
        }
        acknowledgment.acknowledge();
    }

    /**
     * Checks that a ranking alert carries a percentile band the alert supports.
     *
     * @param envelope parsed event envelope.
     * @return false only for a ranking alert with a missing or unsupported percentile.
     */
    private static boolean hasSupportedPercentile(final EventEnvelope<?> envelope) {
        return !RANKING_EVENT_TYPE.equals(envelope.eventType())
                || envelope.payload() instanceof Map<?, ?> payload
                && payload.get(PERCENTILE_FIELD) instanceof String percentile
                && SUPPORTED_PERCENTILES.contains(percentile);
    }

    /**
     * Records a discarded event for observability.
     *
     * @param reason reason the event was discarded.
     */
    private void discard(final String reason) {
        Counter.builder(DISCARDED_METRIC)
                .tag("reason", reason)
                .register(meterRegistry)
                .increment();
    }

    /**
     * Parses a bus payload into an EventEnvelope.
     *
     * @param payload JSON payload.
     * @return event envelope.
     */
    private EventEnvelope<?> readEnvelope(final String payload) {
        try {
            return objectMapper.readValue(payload, EventEnvelope.class);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Could not deserialize event envelope", e);
        }
    }
}
