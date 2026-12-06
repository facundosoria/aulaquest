package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeField;
import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeFormatProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

// A live event is read under the contratos-kafka v8 names only (ChallengeField).
// The names older events were stored with are tried just for the events dated
// before ingestion.challenge.v8-cutover; with no cutover configured there are
// none, and the stored history in another format is not projected.
/**
 * Reads a T03 challenge event stored in {@code ingested_event} into a
 * {@link ChallengeOutcome}, in the contratos-kafka v8 format.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChallengeOutcomeParser {

    /** eventType of an attempt closed with a verdict. */
    public static final String CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";

    /** eventType of an attempt closed without a verdict. */
    public static final String CHALLENGE_ABORTED = "CHALLENGE_ABORTED";

    /** Statuses that count as a pass, contract value first. */
    private static final Set<String> APPROVED_STATUSES = Set.of("APPROVED", "APROBADO");

    /** Statuses that count as a failure; T03 spells the contract value DISAPPROVE. */
    private static final Set<String> DISAPPROVED_STATUSES =
            Set.of("DISAPPROVE", "DISAPPROVED", "DESAPROBADO", "REPROBADO");

    /** JSON mapper used to read the stored payload. */
    private final ObjectMapper objectMapper;

    /** Tells which events predate the v8 cutover and may carry the old names. */
    private final ChallengeFormatProperties formatProperties;

    /**
     * Normalizes a stored T03 event.
     *
     * @param event a CHALLENGE_COMPLETED or CHALLENGE_ABORTED event
     * @return the outcome, empty when the payload cannot be attributed to a
     *     course and a student
     */
    public Optional<ChallengeOutcome> parse(IngestedEvent event) {
        if (event.getPayload() == null) {
            log.warn("Skipping {} eventId={}: no payload", event.getEventType(), event.getEventId());
            return Optional.empty();
        }
        JsonNode payload;
        try {
            payload = objectMapper.readTree(event.getPayload());
        } catch (JsonProcessingException e) {
            log.warn("Skipping {} eventId={}: unreadable payload", event.getEventType(), event.getEventId());
            return Optional.empty();
        }
        if (!payload.isObject()) {
            log.warn("Skipping {} eventId={}: payload is not an object", event.getEventType(), event.getEventId());
            return Optional.empty();
        }

        Instant occurredAt = event.getOccurredAt() == null ? null : event.getOccurredAt().toInstant();
        boolean legacy = formatProperties.isLegacy(occurredAt);
        String courseId = firstAt(payload, ChallengeField.COURSE, legacy);
        String studentId = firstAt(payload, ChallengeField.STUDENT, legacy);
        if (courseId == null || studentId == null) {
            log.warn("Skipping {} eventId={}: no course or student", event.getEventType(), event.getEventId());
            return Optional.empty();
        }

        String status = firstAt(payload, ChallengeField.STATUS, legacy);
        OffsetDateTime completedAt = notAfterReceipt(
                instantOr(firstAt(payload, ChallengeField.COMPLETED_AT, legacy), event.getOccurredAt()), event);
        String challengeId = firstAt(payload, ChallengeField.CHALLENGE, legacy);
        String challengeType = firstAt(payload, ChallengeField.CHALLENGE_TYPE, legacy);
        return Optional.of(new ChallengeOutcome(courseId, studentId, challengeId,
                challengeType == null ? null : challengeType.toUpperCase(Locale.ROOT), lastAttemptOf(payload, legacy),
                verdictOf(event, status), completedAt,
                subtractLiveOf(payload, event.getEventType(), legacy)));
    }

    // resources.subtract_live is the definitive source of a lost life (T03
    // contract 9.3): never inferred from last_attempt, because the reserved
    // policy can be NEVER, LAST_ATTEMPT or EVERY_ATTEMPT. An aborted attempt
    // never moves resources, whatever the payload says; a missing flag means
    // no life was spent (the flag can be absent on legacy events).
    /**
     * Whether the attempt consumed a life.
     *
     * @param payload the payload object
     * @param eventType CHALLENGE_COMPLETED or CHALLENGE_ABORTED
     * @param legacy whether the event predates the v8 cutover
     * @return true only for a completed attempt whose subtract_live is true
     */
    static boolean subtractLiveOf(JsonNode payload, String eventType, boolean legacy) {
        if (CHALLENGE_ABORTED.equals(eventType)) {
            return false;
        }
        Boolean flag = bool(firstAt(payload, ChallengeField.SUBTRACT_LIVE, legacy));
        return Boolean.TRUE.equals(flag);

    }

    // Same rule as the report engine (AttemptFactParser): the flag decides when
    // the engine sends it; without it, the attempt is the last one when its
    // number reaches the allowed ones; with neither, the challenge is open.
    /**
     * Whether the attempt used up the attempts its challenge allows.
     *
     * @param payload the payload of the event
     * @param legacy whether the event predates the v8 cutover
     * @return true when a failure of this attempt fails the challenge
     */
    static boolean lastAttemptOf(JsonNode payload, boolean legacy) {
        Boolean flag = bool(firstAt(payload, ChallengeField.LAST_ATTEMPT, legacy));
        if (flag != null) {
            return flag;
        }
        BigDecimal attemptNumber = nonNegative(firstAt(payload, ChallengeField.ATTEMPT_NUMBER, legacy));
        BigDecimal maxAttempts = nonNegative(firstAt(payload, ChallengeField.MAX_ATTEMPTS, legacy));
        return attemptNumber != null && maxAttempts != null && maxAttempts.signum() > 0
                && attemptNumber.compareTo(maxAttempts) >= 0;
    }

    /**
     * A boolean spelled as text, ignoring case.
     *
     * @param text the text, may be null
     * @return the boolean, null when the text spells none
     */
    static Boolean bool(String text) {
        if (Boolean.TRUE.toString().equalsIgnoreCase(text)) {
            return Boolean.TRUE;
        }
        return Boolean.FALSE.toString().equalsIgnoreCase(text) ? Boolean.FALSE : null;
    }

    /**
     * A non-negative number spelled as text.
     *
     * @param text the text, may be null
     * @return the number, null when the text is none or a negative one
     */
    static BigDecimal nonNegative(String text) {
        if (text == null) {
            return null;
        }
        try {
            BigDecimal value = new BigDecimal(text);
            return value.signum() < 0 ? null : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Maps the status to a verdict; an aborted attempt never has one.
     *
     * @param event the stored event, for its type and id
     * @param status the status as sent, may be null
     * @return the verdict
     */
    static ChallengeVerdict verdictOf(IngestedEvent event, String status) {
        if (CHALLENGE_ABORTED.equals(event.getEventType()) || status == null) {
            return ChallengeVerdict.NONE;
        }
        String normalized = status.toUpperCase(Locale.ROOT);
        if (APPROVED_STATUSES.contains(normalized)) {
            return ChallengeVerdict.APPROVED;
        }
        if (DISAPPROVED_STATUSES.contains(normalized)) {
            return ChallengeVerdict.DISAPPROVED;
        }
        log.warn("Unknown challenge status '{}' in eventId={}, counted as activity only",
                status, event.getEventId());
        return ChallengeVerdict.NONE;
    }

    /**
     * Trimmed text of a field.
     *
     * @param node the JSON object
     * @param field the field name
     * @return the text, null when missing, not textual or blank
     */
    static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isContainerNode()) {
            return null;
        }
        String text = value.asText().trim();
        return text.isEmpty() ? null : text;
    }

    // result.completed_at and the envelope occurredAt both come from the producer's
    // clock, so a clock running ahead moves both. receivedAt is stamped by the
    // Backoffice on ingestion: it is the only instant this service trusts.
    /**
     * Caps the activity instant at the receipt: a future one would freeze
     * lastActivityAt and hide the student's inactivity.
     *
     * @param completedAt the instant sent by the producer, may be null
     * @param event the stored event, for its receivedAt and id
     * @return completedAt, or the receivedAt when it is later
     */
    static OffsetDateTime notAfterReceipt(OffsetDateTime completedAt, IngestedEvent event) {
        OffsetDateTime receivedAt = event.getReceivedAt();
        if (completedAt == null || receivedAt == null || !completedAt.isAfter(receivedAt)) {
            return completedAt;
        }
        log.warn("Activity instant {} is after the receipt of eventId={}, capped to {}",
                completedAt, event.getEventId(), receivedAt);
        return receivedAt;
    }

    /**
     * Text of the first pointer of a field that holds a scalar.
     *
     * @param root the payload
     * @param field the field, with its v8 and legacy pointers
     * @param legacy whether the legacy pointers are tried after the v8 one
     * @return the text, null when no pointer holds one
     */
    static String firstAt(JsonNode root, ChallengeField field, boolean legacy) {
        for (String pointer : field.paths(legacy)) {
            JsonNode value = root.at(pointer);
            if (!value.isMissingNode() && !value.isNull() && !value.isContainerNode()) {
                String text = value.asText().trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    /**
     * Text of the first field present among the given names.
     *
     * @param node the JSON object
     * @param fields candidate field names, in order
     * @return the text, null when none is present
     */
    static String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            String text = text(node, field);
            if (text != null) {
                return text;
            }
        }
        return null;
    }

    /**
     * Parses an ISO-8601 instant, falling back when it is missing or invalid.
     *
     * @param value the instant as sent, e.g. "2026-10-01T12:00:00Z"
     * @param fallback the instant to use otherwise
     * @return the parsed instant or the fallback
     */
    static OffsetDateTime instantOr(String value, OffsetDateTime fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException e) {
            return fallback;
        }
    }
}
