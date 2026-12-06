package com.utn.socialnotifications.notifications.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonSync;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.notifications.dto.PasswordChangedEvent;
import com.utn.socialnotifications.notifications.dto.PasswordChangedPayload;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.service.PasswordChangedEventHandler;
import com.utn.socialnotifications.notifications.service.StudentProfileProjectionService;
import com.utn.socialnotifications.notifications.stream.NotificationStreamRegistry;
import com.utn.socialnotifications.notifications.terms.TermsNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Kafka listener consuming user lifecycle events from {@code users.events} and identity
 * audit events from {@code identity.audit.events}. Both topics share this handler.
 */
@Component
@Profile("kafka")
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessiveParameterList"})
public final class UserLifecycleEventsListener {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(UserLifecycleEventsListener.class);

    /** Dedicated consumer group ID for user lifecycle events. */
    public static final String GROUP_ID = "tpi-notifications-user-lifecycle";

    /** Supported event contract version. */
    private static final int SUPPORTED_VERSION = 1;

    /**
     * Canonical producer name of the Users service, the only one allowed to suspend or reactivate an organization.
     * It is the canonical name in {@code docs/contratos-kafka.md}; any other spelling is ignored.
     */
    static final String DEFAULT_USERS_PRODUCER = "tema-01-users-service";

    /**
     * Producer name of the Users service, keeping backward compatibility for tests and callers.
     */
    static final String USERS_PRODUCER = DEFAULT_USERS_PRODUCER;

    /** Configured producer name of the Users service. */
    @Value("${app.kafka.producers.users:tema-01-users-service}")
    private String usersProducer = DEFAULT_USERS_PRODUCER;

    /** Type reference for envelope with JsonNode payload. */
    private static final TypeReference<EventEnvelope<JsonNode>> ENVELOPE_TYPE =
            new TypeReference<>() { };

    /** JSON object mapper. */
    private final ObjectMapper objectMapper;

    /** Processed events store for idempotency. */
    private final ProcessedEventRepository processedEventRepository;

    /** Domain event handler for password changed events. */
    private final PasswordChangedEventHandler passwordChangedEventHandler;

    /** Projection service updating student profile statuses. */
    private final StudentProfileProjectionService studentProfileProjectionService;

    /** Local SSE connections to close or re-enable on organization lifecycle events. */
    private final NotificationStreamRegistry notificationStreamRegistry;

    /** Notifications for versioned terms and conditions. */
    private final TermsNotificationService termsNotificationService;

    /** Local copy of the global chat directory. */
    private final DirectoryPersonSync directorySync;

    /**
     * Constructs the listener with required dependencies.
     *
     * @param mapper JSON mapper.
     * @param processedEvents repository for idempotency checking.
     * @param handler domain event handler for password changed events.
     * @param projectionService projection service for student profile statuses.
     */
    public UserLifecycleEventsListener(final ObjectMapper mapper,
                                       final ProcessedEventRepository processedEvents,
                                       final PasswordChangedEventHandler handler,
                                       final StudentProfileProjectionService projectionService) {
        this(mapper, processedEvents, handler, projectionService, null, null, null);
    }

    /**
     * Constructs the listener for compatibility with tests that exercise organization lifecycle events.
     *
     * @param mapper JSON mapper.
     * @param processedEvents repository for idempotency checking.
     * @param handler domain event handler for password changed events.
     * @param projectionService projection service updating student profile statuses.
     * @param streamRegistry open notification SSE connections.
     */
    public UserLifecycleEventsListener(final ObjectMapper mapper,
                                       final ProcessedEventRepository processedEvents,
                                       final PasswordChangedEventHandler handler,
                                       final StudentProfileProjectionService projectionService,
                                       final NotificationStreamRegistry streamRegistry) {
        this(mapper, processedEvents, handler, projectionService, streamRegistry, null, null);
    }

    /**
     * Constructs the listener for terms notifications in non-Kafka callers.
     *
     * @param mapper JSON mapper.
     * @param processedEvents repository for idempotency checking.
     * @param handler domain event handler for password changed events.
     * @param projectionService projection service updating student profile statuses.
     * @param termsNotifications service handling versioned terms events.
     */
    public UserLifecycleEventsListener(final ObjectMapper mapper,
                                       final ProcessedEventRepository processedEvents,
                                       final PasswordChangedEventHandler handler,
                                       final StudentProfileProjectionService projectionService,
                                       final TermsNotificationService termsNotifications) {
        this(mapper, processedEvents, handler, projectionService, null, termsNotifications, null);
    }

    /**
     * Constructs the listener with organization and terms notification handling.
     *
     * @param mapper JSON mapper.
     * @param processedEvents repository for idempotency checking.
     * @param handler domain event handler for password changed events.
     * @param projectionService projection service updating student profile statuses.
     * @param streamRegistry open notification SSE connections.
     * @param termsNotifications service delivering terms notifications.
     */
    public UserLifecycleEventsListener(final ObjectMapper mapper,
                                       final ProcessedEventRepository processedEvents,
                                       final PasswordChangedEventHandler handler,
                                       final StudentProfileProjectionService projectionService,
                                       final NotificationStreamRegistry streamRegistry,
                                       final TermsNotificationService termsNotifications) {
        this(mapper, processedEvents, handler, projectionService, streamRegistry, termsNotifications, null);
    }

    /**
     * Constructs the listener with terms and global directory handling.
     *
     * @param mapper JSON mapper.
     * @param processedEvents repository for idempotency checking.
     * @param handler domain event handler for password changed events.
     * @param projectionService projection service for student profile statuses.
     * @param termsNotifications in-app notices for Terms and Conditions versions.
     * @param globalDirectory local copy of the global chat directory.
     */
    public UserLifecycleEventsListener(final ObjectMapper mapper,
                                       final ProcessedEventRepository processedEvents,
                                       final PasswordChangedEventHandler handler,
                                       final StudentProfileProjectionService projectionService,
                                       final TermsNotificationService termsNotifications,
                                       final DirectoryPersonSync globalDirectory) {
        this(mapper, processedEvents, handler, projectionService, null, termsNotifications, globalDirectory);
    }

    /**
     * Constructs the listener with terms and global directory handling using the default Users producer.
     *
     * @param mapper JSON mapper.
     * @param processedEvents repository for idempotency checking.
     * @param handler domain event handler for password changed events.
     * @param projectionService projection service for student profile statuses.
     * @param streamRegistry notification SSE connections.
     * @param termsNotifications in-app notices for Terms and Conditions versions.
     * @param globalDirectory local copy of the global chat directory.
     */
    @Autowired
    public UserLifecycleEventsListener(final ObjectMapper mapper,
                                       final ProcessedEventRepository processedEvents,
                                       final PasswordChangedEventHandler handler,
                                       final StudentProfileProjectionService projectionService,
                                       final NotificationStreamRegistry streamRegistry,
                                       final TermsNotificationService termsNotifications,
                                       final DirectoryPersonSync globalDirectory) {
        this.objectMapper = mapper;
        this.processedEventRepository = processedEvents;
        this.passwordChangedEventHandler = handler;
        this.studentProfileProjectionService = Objects.requireNonNull(
                projectionService, "projectionService must not be null");
        this.notificationStreamRegistry = streamRegistry;
        this.termsNotificationService = termsNotifications;
        this.directorySync = globalDirectory;
    }

    /**
     * Consumes user lifecycle and identity audit events from Kafka.
     *
     * @param rawPayload raw JSON message string.
     * @param acknowledgment manual Kafka acknowledgment.
     */
    @KafkaListener(topics = {
            "${app.kafka.topics.user-events:users.events}",
            "${app.kafka.topics.identity-audit-events:identity.audit.events}"
    }, groupId = "${app.kafka.consumer.users.lifecycle-group:tpi-notifications-user-lifecycle}")
    public void onUserEvent(final String rawPayload, final Acknowledgment acknowledgment) {
        if (rawPayload == null || rawPayload.isBlank()) {
            acknowledgment.acknowledge();
            return;
        }

        final EventEnvelope<JsonNode> envelope;
        try {
            envelope = objectMapper.readValue(rawPayload, ENVELOPE_TYPE);
        } catch (JsonProcessingException ex) {
            LOGGER.error("Failed to deserialize user event envelope: {}", rawPayload, ex);
            acknowledgment.acknowledge();
            return;
        }

        if (envelope == null || envelope.eventType() == null) {
            LOGGER.warn("Received empty envelope or missing eventType");
            acknowledgment.acknowledge();
            return;
        }

        // BR-02: Safely handle unsupported event versions without crashing consumer
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_VERSION) {
            LOGGER.warn("Unsupported eventVersion {} for eventId {}. Skipping.",
                    envelope.eventVersion(), envelope.eventId());
            acknowledgment.acknowledge();
            return;
        }

        // BR-01: Idempotency check
        if (envelope.eventId() != null && processedEventRepository.existsById(envelope.eventId())) {
            LOGGER.debug("Event {} was already processed, skipping", envelope.eventId());
            acknowledgment.acknowledge();
            return;
        }

        routeEvent(envelope);

        if (envelope.eventId() != null) {
            processedEventRepository.save(new ProcessedEvent(
                    envelope.eventId(),
                    Instant.now(),
                    GROUP_ID
            ));
        }

        acknowledgment.acknowledge();
    }

    private void routeEvent(final EventEnvelope<JsonNode> envelope) {
        final String normalizedType = envelope.eventType().replace('_', '-').toUpperCase(Locale.ROOT);

        switch (normalizedType) {
            case "PASSWORD-CHANGED" -> processPasswordChangedEnvelope(envelope);
            case "STUDENT-REGISTERED" -> processStudentRegistered(envelope);
            case "PROFILE-COMPLETED" -> processProfileCompleted(envelope);
            case "TOUR-COMPLETED" -> processTourCompleted(envelope);
            case "ACCOUNT-DEACTIVATED" -> processAccountDeactivated(envelope);
            case "ORGANIZATION-SUSPENDED" -> suspendOrganization(envelope);
            case "ORGANIZATION-REACTIVATED" -> reactivateOrganization(envelope);
            case "TERMS-VERSION-SCHEDULED", "TERMS-VERSION-SCHEDULE-CANCELLED", "TERMS-VERSION-PUBLISHED",
                 "TERMS-VERSION-ENFORCEMENT-REACHED" -> {
                if (termsNotificationService != null) {
                    termsNotificationService.handle(envelope);
                }
            }
            default -> LOGGER.debug("Ignoring unhandled event type {}", envelope.eventType());
        }
    }

    private void suspendOrganization(final EventEnvelope<JsonNode> envelope) {
        UUID organizationId = organizationOfLifecycleEvent(envelope);
        if (organizationId == null) {
            return;
        }
        if (notificationStreamRegistry != null) {
            notificationStreamRegistry.suspendOrganization(organizationId, envelope.eventId());
        }
        LOGGER.info("Closed notification SSE streams for suspended organizationId={} eventId={}",
                organizationId, envelope.eventId());
    }

    private void reactivateOrganization(final EventEnvelope<JsonNode> envelope) {
        UUID organizationId = organizationOfLifecycleEvent(envelope);
        if (organizationId == null) {
            return;
        }
        if (notificationStreamRegistry != null) {
            notificationStreamRegistry.reactivateOrganization(organizationId);
        }
        LOGGER.info("Re-enabled notification SSE streams for organizationId={} eventId={}",
                organizationId, envelope.eventId());
    }

    /**
     * Organization an {@code ORGANIZATION_*} event is about, or null when the event must be ignored.
     * Only the Users service may suspend or reactivate an organization, and the event must name it:
     * a lifecycle event is never attributed to an organization by omission, or a producer that forgets
     * the field could cut off a tenant.
     *
     * @param envelope lifecycle event.
     * @return the organization, or null when the producer is not Users.
     * @throws com.utn.socialnotifications.common.security.MissingEventOrganizationException when the
     *     event names none; the event goes straight to the dead-letter topic.
     */
    private UUID organizationOfLifecycleEvent(final EventEnvelope<JsonNode> envelope) {
        if (!this.usersProducer.equals(envelope.producer())) {
            LOGGER.warn("Ignoring {} eventId={} from producer '{}': only '{}' may change an organization's state",
                    envelope.eventType(), envelope.eventId(), envelope.producer(), this.usersProducer);
            return null;
        }
        return EventOrganization.require(extractOrganizationId(envelope));
    }

    /**
     * Configures the Users producer name for test or environment overrides.
     *
     * @param configuredProducer configured producer name to match against incoming envelopes.
     */
    void setUsersProducer(final String configuredProducer) {
        this.usersProducer = configuredProducer != null && !configuredProducer.isBlank()
                ? configuredProducer : DEFAULT_USERS_PRODUCER;
    }

    /**
     * Returns the authorized Users producer name.
     *
     * @return active producer name configured for Users lifecycle events.
     */
    String getUsersProducer() {
        return usersProducer;
    }

    private UUID extractOrganizationId(final EventEnvelope<JsonNode> envelope) {
        if (envelope.organizationId() != null) {
            return envelope.organizationId();
        }
        JsonNode payload = envelope.payload();
        if (payload != null && payload.hasNonNull("organization_id")) {
            try {
                return UUID.fromString(payload.path("organization_id").asText());
            } catch (IllegalArgumentException exception) {
                LOGGER.warn("Ignoring invalid organization_id on eventId={}", envelope.eventId());
                return null;
            }
        }
        return null;
    }

    private void processPasswordChangedEnvelope(final EventEnvelope<JsonNode> envelope) {
        final UUID organizationId = EventOrganization.require(extractOrganizationId(envelope));
        try {
            final PasswordChangedPayload payload = objectMapper.treeToValue(
                    envelope.payload(), PasswordChangedPayload.class);
            if (payload == null || payload.userId() == null || payload.changedAt() == null) {
                LOGGER.error("PasswordChangedPayload missing mandatory fields for eventId: {}",
                        envelope.eventId());
                return;
            }

            final UUID studentId = UUID.fromString(payload.userId());
            final Instant changedAt = Instant.parse(payload.changedAt());
            final PasswordChangedEvent domainEvent = new PasswordChangedEvent(studentId, organizationId, changedAt);

            passwordChangedEventHandler.handle(domainEvent);
        } catch (Exception ex) {
            LOGGER.error("Error processing password changed event for eventId: {}",
                    envelope.eventId(), ex);
        }
    }

    private void processStudentRegistered(final EventEnvelope<JsonNode> envelope) {
        final UUID userId = extractUserId(envelope);
        if (userId != null) {
            final Instant timestamp = envelope.timestamp() != null ? envelope.timestamp() : Instant.now();
            final UUID organizationId = EventOrganization.require(extractOrganizationId(envelope));
            studentProfileProjectionService.onStudentRegistered(userId, organizationId, timestamp);
            updateDirectory(userId, organizationId, false);
        }
    }

    private void processProfileCompleted(final EventEnvelope<JsonNode> envelope) {
        final UUID userId = extractUserId(envelope);
        if (userId != null) {
            final Instant completedAt = extractTimestamp(envelope, "completed_at");
            studentProfileProjectionService.onProfileCompleted(
                    userId, EventOrganization.require(extractOrganizationId(envelope)), completedAt);
        }
    }

    private void processTourCompleted(final EventEnvelope<JsonNode> envelope) {
        final UUID userId = extractUserId(envelope);
        if (userId != null) {
            final Instant completedAt = extractTimestamp(envelope, "completed_at");
            studentProfileProjectionService.onTourCompleted(
                    userId, EventOrganization.require(extractOrganizationId(envelope)), completedAt);
        }
    }

    private void processAccountDeactivated(final EventEnvelope<JsonNode> envelope) {
        final UUID userId = extractUserId(envelope);
        if (userId != null) {
            final Instant timestamp = envelope.timestamp() != null ? envelope.timestamp() : Instant.now();
            final UUID organizationId = EventOrganization.require(extractOrganizationId(envelope));
            studentProfileProjectionService.onAccountDeactivated(userId, organizationId, timestamp);
            updateDirectory(userId, organizationId, true);
        }
    }

    /**
     * Brings the global chat directory up to date with one account. A failure, such as tpi-users
     * being down, is only logged: the nightly reconciliation fixes the row, and the event is still
     * acknowledged so the student profile projection is not processed twice.
     *
     * @param userId account that changed.
     * @param organizationId organization the event named.
     * @param deactivated whether the account was deactivated.
     */
    private void updateDirectory(final UUID userId, final UUID organizationId, final boolean deactivated) {
        try {
            if (deactivated) {
                directorySync.deactivate(userId);
            } else {
                directorySync.refresh(userId, organizationId);
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Global chat directory not updated for user {}; the reconciliation will", userId, ex);
        }
    }

    private UUID extractUserId(final EventEnvelope<JsonNode> envelope) {
        try {
            final JsonNode payload = envelope.payload();
            if (payload == null) {
                return null;
            }
            JsonNode userNode = payload.get("user_id");
            if (userNode != null && !userNode.isNull()) {
                return UUID.fromString(userNode.asText());
            }
        } catch (Exception ex) {
            LOGGER.error("Failed to extract userId from eventId: {}", envelope.eventId(), ex);
        }
        return null;
    }

    private Instant extractTimestamp(final EventEnvelope<JsonNode> envelope, final String fieldName) {
        try {
            final JsonNode payload = envelope.payload();
            final JsonNode value = payload.get(fieldName);
            if (value != null) {
                return Instant.parse(value.asText());
            }
        } catch (Exception ex) {
            LOGGER.debug("Could not parse {} from payload, falling back to envelope timestamp", fieldName);
        }
        return envelope.timestamp() != null ? envelope.timestamp() : Instant.now();
    }
}
