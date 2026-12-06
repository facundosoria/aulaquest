package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.attempts.service.AccountingRejectionRecorder;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingReversalRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingSettlementRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.RectificationPublication;
import ar.edu.utn.frc.tup.p4.attempts.model.AccountingAdjustmentAmounts;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Consumes Accounting liquidation, reversal and rectification adjustment outcomes. */
@Component
@SuppressWarnings("PMD.GodClass")
public class AccountingRejectionListener {
    /** Permanent outcome handling and unexpected outcome failures are auditable. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AccountingRejectionListener.class);
    /** Accounting service identity publishing liquidation outcomes. */
    public static final String ACCOUNTING_PRODUCER = "tema-08-accounting-service";
    /** Accounting event type carrying a rejected liquidation or cancellation. */
    public static final String LIQUIDATION_REJECTED = "LIQUIDATION_REJECTED";
    /** Accounting event type confirming an applied liquidation or cancellation. */
    public static final String LIQUIDATION_APPLIED = "LIQUIDATION_APPLIED";
    /** Accounting event type confirming an applied reversal. */
    public static final String LIQUIDATION_REVERSED = "LIQUIDATION_REVERSED";
    /** Accounting event type carrying a declined reversal. */
    public static final String LIQUIDATION_REVERSAL_REJECTED = "LIQUIDATION_REVERSAL_REJECTED";
    /** Accounting event type confirming a rectified result adjustment. */
    public static final String LIQUIDATION_ADJUSTED = "LIQUIDATION_ADJUSTED";
    /** Accounting event type carrying a declined rectified result adjustment. */
    public static final String LIQUIDATION_ADJUSTMENT_REJECTED = "LIQUIDATION_ADJUSTMENT_REJECTED";
    /** Accounting life ledger debit; a challenge debit to zero lives is a depletion. */
    public static final String LIFE_DEBITED = "LIFE_DEBITED";
    /** Accounting compensating life ledger entry that undoes a debit. */
    public static final String LIFE_MOVEMENT_REVERSED = "LIFE_MOVEMENT_REVERSED";
    /** Accounting event type for a life hold released without closing the attempt. */
    public static final String LIFE_HOLD_RELEASED = "LIFE_HOLD_RELEASED";
    /** Current Accounting event contract version. */
    private static final int EVENT_VERSION = 1;
    /** Maximum length accepted for a confirmed life outcome reason. */
    private static final int MAX_REASON_LENGTH = 64;
    /** Every Accounting outcome this service records. */
    private static final Set<String> HANDLED_TYPES = Set.of(
            LIQUIDATION_APPLIED, LIQUIDATION_REJECTED,
            LIQUIDATION_REVERSED, LIQUIDATION_REVERSAL_REJECTED,
            LIQUIDATION_ADJUSTED, LIQUIDATION_ADJUSTMENT_REJECTED,
            LIFE_DEBITED, LIFE_MOVEMENT_REVERSED, LIFE_HOLD_RELEASED);

    /** Jackson 3 event envelope parser. */
    private final ObjectMapper objectMapper;
    /** Transactional rejection persistence. */
    private final AccountingRejectionRecorder recorder;
    /** Transactional confirmation persistence. */
    private final AccountingSettlementRecorder settlements;
    /** Transactional reversal outcome persistence. */
    private final AccountingReversalRecorder reversals;
    /** Organization check of every outcome against its attempt. */
    private final EventOrganizationGuard organizations;
    /** Transactional rectified result answer persistence. */
    private final RectificationPublication rectifications;
    /** Life ledger and life-hold release events. */
    private final AccountingLifeLedgerHandler lifeLedger;


    /** Creates the Accounting event adapter.
     * @param mapper event parser
     * @param rejectionRecorder rejection use case
     * @param settlementRecorder confirmation use case
     * @param reversalRecorder reversal outcome use case
     * @param rectificationPublication rectified answer use case
     * @param organizationGuard organization check
     * @param lifeLedgerHandler life ledger and life-hold release handling */
    @SuppressWarnings("PMD.CommentSize")
    public AccountingRejectionListener(ObjectMapper mapper, AccountingRejectionRecorder rejectionRecorder,
            AccountingSettlementRecorder settlementRecorder, AccountingReversalRecorder reversalRecorder,
            RectificationPublication rectificationPublication,
            EventOrganizationGuard organizationGuard, AccountingLifeLedgerHandler lifeLedgerHandler) {

        objectMapper = mapper;
        recorder = rejectionRecorder;
        settlements = settlementRecorder;
        reversals = reversalRecorder;
        rectifications = rectificationPublication;
        organizations = organizationGuard;
        lifeLedger = lifeLedgerHandler;
    }

    /** Consumes a UTF-8 JSON envelope.
     * @param message event payload
     */
    @KafkaListener(id = "accounting-rejection",
            topics = "${app.kafka.topic.accounting-events:accounting.events}",
            groupId = "${app.kafka.consumer.accounting-group-id:engine-challenge-accounting-rejection}",
            containerFactory = "accountingEventListenerFactory")
    public void onMessage(String message) {
        JsonNode event;
        try {
            event = objectMapper.readTree(message);
        } catch (JacksonException malformed) {
            throw new UnprocessableChallengeEventException("Malformed Accounting JSON", malformed);
        }
        String producer;
        String type;
        try {
            producer = event.path("producer").asText();
            type = event.path("event_type").asText();
        } catch (JacksonException malformed) {
            throw new UnprocessableChallengeEventException("Malformed Accounting envelope", malformed);
        }
        if (!ACCOUNTING_PRODUCER.equals(producer) || !HANDLED_TYPES.contains(type)) {
            return;
        }
        JsonNode version = event.path("event_version");
        if (!version.isIntegralNumber()) {
            LOGGER.warn("ACCOUNTING_EVENT_SKIPPED producer={} eventType={} eventId={} reason=malformed-version",
                    producer, type, safeEventId(event));
            throw new UnprocessableChallengeEventException("Malformed Accounting event version");
        }
        if (version.asInt() != EVENT_VERSION) {
            LOGGER.warn("ACCOUNTING_EVENT_SKIPPED producer={} eventType={} eventId={} reason=unsupported-version",
                    producer, type, safeEventId(event));
            throw new UnprocessableChallengeEventException("Unsupported Accounting event version");
        }
        try {
            UUID eventId = UUID.fromString(event.path("event_id").asText());
            JsonNode payload = event.path("payload");
            if (payload.isMissingNode() || payload.isNull()) {
                throw new IllegalArgumentException("Liquidation payload is missing");
            }
            if (LIFE_DEBITED.equals(type) || LIFE_MOVEMENT_REVERSED.equals(type)) {
                lifeLedger.handle(event, type, eventId, payload, organizations);
                return;
            }
            if (LIFE_HOLD_RELEASED.equals(type)) {
                lifeLedger.recordHoldRelease(event, eventId, payload, organizations);
                return;
            }
            UUID correlationId = UUID.fromString(payload.path("correlation_id").asText());
            UUID attemptId = UUID.fromString(payload.path("attempt_id").asText());
            UUID studentId = UUID.fromString(payload.path("student_id").asText());
            UUID courseId = UUID.fromString(payload.path("course_id").asText());
            organizations.requireAttempt(event, attemptId);
            dispatch(type, eventId, correlationId, attemptId, studentId, courseId, payload);
        } catch (IllegalArgumentException | JacksonException permanent) {
            LOGGER.warn("ACCOUNTING_EVENT_SKIPPED producer={} eventType={} eventId={} reason={}",
                    producer, type, safeEventId(event), permanent.getMessage());
            throw new UnprocessableChallengeEventException("Invalid Accounting outcome", permanent);
        }
    }

    static String requiredText(JsonNode payload, String field) {
        String text = optionalText(payload, field);
        if (text == null) {
            throw new IllegalArgumentException(field + " is missing");
        }
        return text;
    }

    // Routes one correlated outcome to the use case that records it.
    private void dispatch(String type, UUID eventId, UUID correlationId, UUID attemptId,
            UUID studentId, UUID courseId, JsonNode payload) {
        switch (type) {
            case LIQUIDATION_APPLIED ->
                recordAppliedConfirmation(eventId, correlationId, attemptId, studentId, courseId, payload);
            case LIQUIDATION_REJECTED ->
                recorder.record(eventId, correlationId, attemptId, studentId, courseId,
                        payload.path("reason").asText(),
                        serializeInvalidFields(payload.path("invalid_fields")));
            case LIQUIDATION_REVERSED ->
                recordAppliedReversal(eventId, correlationId, attemptId, studentId, courseId, payload);
            case LIQUIDATION_REVERSAL_REJECTED ->
                reversals.recordRejected(eventId, correlationId, attemptId, studentId, courseId,
                        payload.path("reason").asText());
            case LIQUIDATION_ADJUSTED ->
                recordAppliedAdjustment(eventId, correlationId, attemptId, studentId, courseId, payload);
            case LIQUIDATION_ADJUSTMENT_REJECTED ->
                rectifications.recordRejected(eventId, correlationId, attemptId, studentId, courseId,
                        resultRevision(payload), payload.path("reason").asText());
            default ->
                LOGGER.warn("ACCOUNTING_EVENT_SKIPPED reason=unhandled-outcome eventType={}", type);
        }
    }

    private void recordAppliedConfirmation(UUID eventId, UUID correlationId, UUID attemptId,
            UUID studentId, UUID courseId, JsonNode payload) {
        Integer revision = resultRevision(payload);
        Integer delta = lifeDelta(payload);
        Integer netDelta = netLifeDelta(payload);
        if (delta != null && netDelta != null && !Objects.equals(delta, netDelta)) {
            throw new IllegalArgumentException("Closure confirmation life_delta and net_life_delta do not match");
        }
        Integer resolvedDelta = delta != null ? delta : netDelta;
        String lifeReason = optionalText(payload, "life_reason");
        if (resolvedDelta == null && lifeReason == null) {
            settlements.record(eventId, correlationId, attemptId, studentId, courseId);
            return;
        }
        Integer version = optionalInteger(payload, "outcome_version");
        String settlementStatus = optionalText(payload, "settlement_status");
        if (revision == null || revision != 0 || version == null || version != 1 || netDelta == null
                || !("SETTLED".equals(settlementStatus) || "ABORTED".equals(settlementStatus))) {
            LOGGER.warn("ACCOUNTING_LIFE_DATA_DROPPED eventId={} attemptId={} revision={} outcomeVersion={} "
                    + "settlementStatus={} reason=incomplete-closure-life-payload",
                    eventId, attemptId, revision, version, settlementStatus);
            settlements.record(eventId, correlationId, attemptId, studentId, courseId);
            return;
        }
        settlements.record(eventId, correlationId, attemptId, studentId, courseId,
                new AccountingSettlementRecorder.SettlementOutcomeDetails(netDelta, lifeReason, version, settlementStatus));
    }

    private void recordAppliedReversal(UUID eventId, UUID correlationId, UUID attemptId,
            UUID studentId, UUID courseId, JsonNode payload) {
        Integer revision = resultRevision(payload);
        Integer delta = lifeDelta(payload);
        Integer netDelta = netLifeDelta(payload);
        String lifeReason = optionalText(payload, "life_reason");
        Integer outcomeVersion = optionalInteger(payload, "outcome_version");
        if (revision == null || netDelta == null || outcomeVersion == null
                || !"REVERSED".equals(optionalText(payload, "settlement_status"))) {
            reversals.recordApplied(eventId, correlationId, attemptId, studentId, courseId);
            return;
        }
        reversals.recordApplied(eventId, correlationId, attemptId, studentId, courseId,
                AccountingReversalRecorder.ReversalOutcomeDetails.applied(
                        revision, delta, netDelta, lifeReason, outcomeVersion));
    }

    private void recordAppliedAdjustment(UUID eventId, UUID correlationId, UUID attemptId,
            UUID studentId, UUID courseId, JsonNode payload) {
        Integer revision = resultRevision(payload);
        BigDecimal coinsDelta = decimal(payload, "coins_delta");
        BigDecimal coinsTotal = decimal(payload, "coins_total");
        Integer delta = lifeDelta(payload);
        Integer netDelta = netLifeDelta(payload);
        String lifeReason = optionalText(payload, "life_reason");
        Integer outcomeVersion = optionalInteger(payload, "outcome_version");
        if (revision == null || netDelta == null || outcomeVersion == null
                || !"RECTIFIED".equals(optionalText(payload, "settlement_status"))) {
            rectifications.recordAdjusted(eventId, correlationId, attemptId, studentId, courseId, revision,
                    new AccountingAdjustmentAmounts(coinsDelta, coinsTotal, delta));
            return;
        }
        rectifications.recordAdjusted(eventId, correlationId, attemptId, studentId, courseId, revision,
                new RectificationPublication.AdjustedOutcome(
                        coinsDelta, coinsTotal, delta, netDelta, lifeReason, outcomeVersion));
    }

    // Absent in a rejection Accounting could not read (contract, section 8).
    private static Integer resultRevision(JsonNode payload) {
        return optionalInteger(payload, "result_revision");
    }

    // Absent before Accounting's stage 2 (contract v0.2, section 8).
    private static Integer lifeDelta(JsonNode payload) {
        return optionalInteger(payload, "life_delta");
    }

    private static Integer netLifeDelta(JsonNode payload) {
        return optionalInteger(payload, "net_life_delta");
    }

    private static Integer optionalInteger(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isIntegralNumber()) {
            throw new IllegalArgumentException(field + " must be an integer");
        }
        return value.asInt();
    }

    private static String optionalText(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw new IllegalArgumentException(field + " must be a string");
        }
        String text = value.asText();
        if (text.isBlank()) {
            throw new IllegalArgumentException(field + " cannot be blank");
        }
        if (text.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException(field + " exceeds 64 characters");
        }
        return text;
    }

    private static BigDecimal decimal(JsonNode payload, String field) {
        JsonNode value = payload.path(field);
        if (!value.isNumber()) {
            throw new IllegalArgumentException(field + " must be a number");
        }
        return value.decimalValue();
    }

    private String safeEventId(JsonNode event) {
        try {
            return event.path("event_id").asText();
        } catch (JacksonException malformed) {
            return "unknown";
        }
    }

    private String serializeInvalidFields(JsonNode invalidFields) {
        if (invalidFields.isMissingNode() || invalidFields.isNull()) {
            return null;
        }
        if (!invalidFields.isArray()) {
            throw new IllegalArgumentException("invalid_fields must be an array");
        }
        try {
            return objectMapper.writeValueAsString(invalidFields);
        } catch (JacksonException failure) {
            throw new IllegalArgumentException("invalid_fields is not serializable", failure);
        }
    }
}
