package com.utn.socialnotifications.notifications.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.security.EventOrganization;
import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.ProcessedEvent;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.shared.kafka.ContractEnvelope;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.shared.kafka.ContractPayload;
import com.utn.socialnotifications.shared.kafka.FieldAliases;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Notifies a student when a teacher or admin manually credits or debits coins (Accounting #417).
 *
 * <p>It reacts to {@code BALANCE_CREDITED}/{@code BALANCE_DEBITED} events whose
 * {@code movement_type} is {@code MANUAL_GRANT_CREDIT} or {@code MANUAL_GRANT_DEBIT}, and to the
 * {@code MOVEMENT_REVERSED} (movement type {@code COINS_REVERSAL}) that voids one of those grants
 * (Accounting #422). A reversal is told apart from other reversals, such as a settled challenge
 * attempt, because its {@code source_reference_id} is the {@code grant_id} already stored on the
 * grant notification the same student received. Other movements and unrelated accounting events are
 * ignored.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public class AccountingManualGrantListener {

    /** Dedicated consumer group for accounting manual grant notifications. */
    public static final String GROUP_ID = "tpi-notifications-accounting-grant";

    /** Balance credited event. */
    private static final String BALANCE_CREDITED = "BALANCE_CREDITED";

    /** Balance debited event. */
    private static final String BALANCE_DEBITED = "BALANCE_DEBITED";

    /** Reversal event published when a manual grant is voided. */
    private static final String MOVEMENT_REVERSED = "MOVEMENT_REVERSED";

    /** Movement type of the compensating entry that voids a manual grant. */
    private static final String COINS_REVERSAL = "COINS_REVERSAL";

    /** Notification type stored when a manual grant is voided. */
    private static final String MANUAL_GRANT_VOID = "MANUAL_GRANT_VOID";

    /** Manual grant movement types that must notify the student. */
    private static final Set<String> MANUAL_GRANT_TYPES = Set.of("MANUAL_GRANT_CREDIT", "MANUAL_GRANT_DEBIT");

    /** Only version 1 of the envelope is supported. */
    private static final int SUPPORTED_EVENT_VERSION = 1;

    /** Payload field carrying the student. */
    private static final FieldAliases STUDENT_ID = new FieldAliases("student_id", "studentId");

    /** Payload field carrying the movement type. */
    private static final FieldAliases MOVEMENT_TYPE = new FieldAliases("movement_type", "movementType");

    /** Payload field carrying the signed amount. */
    private static final FieldAliases AMOUNT = new FieldAliases("amount");

    /** Payload field carrying the grant (or voided grant) identifier. */
    private static final FieldAliases SOURCE_REFERENCE_ID =
            new FieldAliases("source_reference_id", "sourceReferenceId");

    /** Payload field carrying the balance after the movement. */
    private static final FieldAliases TOTAL_BALANCE = new FieldAliases("total_balance", "totalBalance");

    /** Payload field carrying the reason. */
    private static final FieldAliases DESCRIPTION = new FieldAliases("description", "reason");

    /** Fallback reason when the event does not provide one. */
    private static final String DEFAULT_REASON = "Ajuste manual de monedas";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingManualGrantListener.class);

    /** Contract reader. */
    private final ContractEventReader eventReader;

    /** Idempotency store. */
    private final ProcessedEventRepository processedEventRepository;

    /** User notification persistence. */
    private final UserNotificationRepository userNotificationRepository;

    /** Publishes the notification to the bell/stream after it is saved. */
    private final UserNotificationService userNotificationService;

    /** Sanitizes free-text reasons before persisting them. */
    private final HtmlSanitizer htmlSanitizer;

    /** Serializes localization params. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the listener.
     *
     * @param reader contract reader.
     * @param processedEvents idempotency store.
     * @param notifications user notification persistence.
     * @param notificationService notification publisher.
     * @param sanitizer reason sanitizer.
     * @param mapper JSON mapper for localization params.
     */
    public AccountingManualGrantListener(final ContractEventReader reader,
                                         final ProcessedEventRepository processedEvents,
                                         final UserNotificationRepository notifications,
                                         final UserNotificationService notificationService,
                                         final HtmlSanitizer sanitizer,
                                         final ObjectMapper mapper) {
        this.eventReader = reader;
        this.processedEventRepository = processedEvents;
        this.userNotificationRepository = notifications;
        this.userNotificationService = notificationService;
        this.htmlSanitizer = sanitizer;
        this.objectMapper = mapper;
    }

    /**
     * Consumes one Accounting event and notifies the student for manual coin grants.
     *
     * @param payload raw JSON envelope.
     * @param acknowledgment manual acknowledgment.
     */
    @Transactional
    @KafkaListener(topics = "${app.kafka.topics.accounting-events:accounting.events}",
            groupId = "${app.kafka.consumer.notifications.accounting-grant-group:tpi-notifications-accounting-grant}")
    public void onAccountingEvent(final String payload, final Acknowledgment acknowledgment) {
        if (payload == null || payload.isBlank()) {
            acknowledgment.acknowledge();
            return;
        }
        final ContractEnvelope envelope = read(payload);
        if (envelope == null || !isHandledEvent(envelope.eventType())) {
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventVersion() == null || envelope.eventVersion() != SUPPORTED_EVENT_VERSION) {
            LOGGER.warn("Discarding {} with unsupported eventVersion {}", envelope.eventType(), envelope.eventVersion());
            acknowledgment.acknowledge();
            return;
        }
        if (envelope.eventId() == null) {
            LOGGER.warn("Discarding {} without event_id", envelope.eventType());
            acknowledgment.acknowledge();
            return;
        }
        if (processedEventRepository.existsById(envelope.eventId())) {
            acknowledgment.acknowledge();
            return;
        }
        final ContractPayload body = envelope.payload();
        if (body == null) {
            LOGGER.warn("Discarding {} {} without payload", envelope.eventType(), envelope.eventId());
            acknowledgment.acknowledge();
            return;
        }
        final String movementType = body.text(MOVEMENT_TYPE);
        final UUID studentId = body.uuid(STUDENT_ID);
        final UserNotification notification;
        if (MOVEMENT_REVERSED.equals(envelope.eventType())) {
            notification = COINS_REVERSAL.equals(movementType) ? voidNotification(envelope, body, studentId) : null;
        } else {
            notification = movementType != null && MANUAL_GRANT_TYPES.contains(movementType)
                    ? grantNotification(envelope, body, studentId, movementType) : null;
        }
        if (notification != null) {
            userNotificationRepository.save(notification);
            processedEventRepository.save(
                    new ProcessedEvent(envelope.eventId(), Instant.now(), GROUP_ID));
            userNotificationService.publishReceived(notification);
        }
        acknowledgment.acknowledge();
    }

    private UserNotification grantNotification(final ContractEnvelope envelope,
                                               final ContractPayload body,
                                               final UUID studentId,
                                               final String movementType) {
        if (studentId == null) {
            LOGGER.warn("Discarding {} {} without student_id", envelope.eventType(), envelope.eventId());
            return null;
        }
        final UUID organizationId = EventOrganization.require(envelope.organizationId());
        final String reason = reason(body);
        final String amountText = amountText(body);
        final String title = BALANCE_CREDITED.equals(envelope.eventType())
                ? "Te acreditaron monedas" : "Te descontaron monedas";
        final String notificationBody = TextLimiter.truncate(
                "Monto: " + amountText + " monedas. Motivo: " + reason + ".", UserNotification.BODY_LENGTH);
        // The grant_id is kept as reference key so a later void can be matched to this notice.
        final UserNotification notification = UserNotification.forReference(
                UUID.randomUUID(),
                new NotificationOwner(studentId, organizationId),
                new UserNotification.ReferencedContent(
                        TextLimiter.truncate(title, UserNotification.TITLE_LENGTH), notificationBody, null),
                createdAt(envelope),
                new UserNotification.ReferenceSource(
                        movementType, body.text(SOURCE_REFERENCE_ID), envelope.eventId()));
        final Map<String, String> params = new LinkedHashMap<>();
        params.put("amount", amountText);
        params.put("reason", reason);
        notification.withLocalization(toJson(params), UserNotification.TEXT_SOURCE_SYSTEM);
        return notification;
    }

    /**
     * Builds the notice for a voided manual grant, or {@code null} when the reversal does not
     * belong to a manual grant this student was notified about.
     *
     * @param envelope accounting envelope.
     * @param body reversal payload.
     * @param studentId student whose balance was reversed.
     * @return the unsaved notification, or {@code null} when the reversal is not a manual grant void.
     */
    private UserNotification voidNotification(final ContractEnvelope envelope,
                                              final ContractPayload body,
                                              final UUID studentId) {
        final String grantId = body.text(SOURCE_REFERENCE_ID);
        if (studentId == null || grantId == null || grantId.isBlank()) {
            return null;
        }
        final UUID organizationId = EventOrganization.require(envelope.organizationId());
        if (!userNotificationRepository.existsByUserIdAndOrganizationIdAndReferenceKeyAndNotificationTypeIn(
                studentId, organizationId, grantId, MANUAL_GRANT_TYPES)) {
            return null;
        }
        // A grant is voided once: a second reversal for the same grant, even with a new event_id, adds no notice.
        if (userNotificationRepository.existsByUserIdAndOrganizationIdAndReferenceKeyAndNotificationTypeIn(
                studentId, organizationId, grantId, Set.of(MANUAL_GRANT_VOID))) {
            return null;
        }
        final String amountText = amountText(body);
        final String balanceText = balanceText(body);
        final StringBuilder text = new StringBuilder("Monto: ").append(amountText).append(" monedas.");
        final Map<String, String> params = new LinkedHashMap<>();
        params.put("amount", amountText);
        if (balanceText != null) {
            text.append(" Saldo actual: ").append(balanceText).append('.');
            params.put("balance", balanceText);
        }
        final UserNotification notification = UserNotification.forReference(
                UUID.randomUUID(),
                new NotificationOwner(studentId, organizationId),
                new UserNotification.ReferencedContent(
                        "Se anuló un ajuste de monedas",
                        TextLimiter.truncate(text.toString(), UserNotification.BODY_LENGTH),
                        null),
                createdAt(envelope),
                new UserNotification.ReferenceSource(MANUAL_GRANT_VOID, grantId, envelope.eventId()));
        notification.withLocalization(toJson(params), UserNotification.TEXT_SOURCE_SYSTEM);
        return notification;
    }

    private static Instant createdAt(final ContractEnvelope envelope) {
        return envelope.timestamp() != null ? envelope.timestamp() : Instant.now();
    }

    private String toJson(final Map<String, String> params) {
        try {
            return objectMapper.writeValueAsString(params);
        } catch (final JsonProcessingException ex) {
            LOGGER.debug("Could not serialize manual grant localization params", ex);
            return null;
        }
    }

    private static boolean isHandledEvent(final String eventType) {
        return BALANCE_CREDITED.equals(eventType) || BALANCE_DEBITED.equals(eventType)
                || MOVEMENT_REVERSED.equals(eventType);
    }

    private String reason(final ContractPayload body) {
        final String raw = body.text(DESCRIPTION);
        if (raw == null || raw.isBlank()) {
            return DEFAULT_REASON;
        }
        final String sanitized = htmlSanitizer.stripToPlainText(raw).strip();
        return sanitized.isBlank() ? DEFAULT_REASON : sanitized;
    }

    private static String amountText(final ContractPayload body) {
        final JsonNode node = body.node(AMOUNT);
        if (node == null || node.isNull()) {
            return "0.00";
        }
        try {
            final BigDecimal amount = node.decimalValue().setScale(2, RoundingMode.HALF_UP);
            final BigDecimal absolute = amount.abs();
            final String sign = amount.signum() >= 0 ? "+" : "-";
            return sign + absolute.toPlainString();
        } catch (final ArithmeticException | NumberFormatException ex) {
            return node.asText("0.00");
        }
    }

    private static String balanceText(final ContractPayload body) {
        final JsonNode node = body.node(TOTAL_BALANCE);
        if (node == null || !node.isNumber()) {
            return null;
        }
        return node.decimalValue().setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private ContractEnvelope read(final String payload) {
        try {
            return eventReader.read(payload);
        } catch (final JsonProcessingException ex) {
            LOGGER.warn("Discarding unreadable accounting event", ex);
            return null;
        }
    }
}
