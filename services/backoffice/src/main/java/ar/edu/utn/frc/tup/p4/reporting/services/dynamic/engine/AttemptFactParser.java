package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeField;
import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeFormatProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

// A live event is read under the contratos-kafka v8 names only. The names older
// events were stored with are tried just for the events dated before
// ingestion.challenge.v8-cutover (see ChallengeField).
/**
 * Reads a stored T03 challenge event into an {@link AttemptFact}, in the
 * contratos-kafka v8 format. It never throws: unreadable values become null
 * and an event without course or student is skipped. Every place the parser
 * looks at is a {@link ChallengeField}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AttemptFactParser {

    /** Event type of an attempt closed with a verdict. */
    public static final String CHALLENGE_COMPLETED = "CHALLENGE_COMPLETED";

    /** Event type of an attempt closed without a verdict. */
    public static final String CHALLENGE_ABORTED = "CHALLENGE_ABORTED";

    /** Event types that close an attempt: the only ones the engine reads. */
    public static final List<String> EVENT_TYPES = List.of(CHALLENGE_COMPLETED, CHALLENGE_ABORTED);

    /** Text spelling of true, compared ignoring case. */
    private static final String TRUE_TEXT = "true";

    /** Text spelling of false, compared ignoring case. */
    private static final String FALSE_TEXT = "false";

    /** Statuses that count as a pass, contract value first. */
    private static final Set<String> APPROVED_STATUSES = Set.of("APPROVED", "APROBADO");

    /** Statuses that count as a failure; T03 spells it DISAPPROVE. */
    private static final Set<String> DISAPPROVED_STATUSES =
            Set.of("DISAPPROVE", "DISAPPROVED", "DESAPROBADO", "REPROBADO");

    /** JSON mapper used to read the stored payload. */
    private final ObjectMapper objectMapper;

    /** Tells which events predate the v8 cutover and may carry the old names. */
    private final ChallengeFormatProperties formatProperties;

    /**
     * Normalizes a stored T03 event, dated with its envelope timestamp.
     * @param eventId id of the event, only used to report a skipped one
     * @param eventType type of the event, one of {@link #EVENT_TYPES}
     * @param occurredAt timestamp of the envelope, what periods compare to
     * @param payload payload of the event, as JSON text
     * @return the fact, or empty when the event cannot be attributed
     */
    public Optional<AttemptFact> parse(String eventId, String eventType, Instant occurredAt, String payload) {
        if (occurredAt == null || eventType == null || !EVENT_TYPES.contains(eventType)) {
            return Optional.empty();
        }
        JsonNode root = read(payload);
        boolean legacy = formatProperties.isLegacy(occurredAt);
        String courseId = first(root, ChallengeField.COURSE, legacy, AttemptFactParser::text);
        String studentId = first(root, ChallengeField.STUDENT, legacy, AttemptFactParser::text);
        if (courseId == null || studentId == null) {
            log.warn("Skipping {} eventId={}: no readable course or student", eventType, eventId);
            return Optional.empty();
        }
        return Optional.of(AttemptFact.builder()
                .courseId(courseId)
                .studentId(studentId)
                .challengeId(first(root, ChallengeField.CHALLENGE, legacy, AttemptFactParser::text))
                .challengeType(upperCase(first(root, ChallengeField.CHALLENGE_TYPE, legacy, AttemptFactParser::text)))
                .occurredAt(occurredAt)
                .verdict(verdictOf(eventType, first(root, ChallengeField.STATUS, legacy, AttemptFactParser::text)))
                .lastAttempt(lastAttemptOf(root, legacy))
                .resolutionSeconds(first(root, ChallengeField.RESOLUTION_TIME, legacy, AttemptFactParser::number))
                .xp(first(root, ChallengeField.XP, legacy, AttemptFactParser::number))
                .build());
    }

    // Anything unreadable becomes a missing node. A payload stored as a JSON
    // string (encoded twice) is parsed once more before giving up.
    private JsonNode read(String payload) {
        if (payload == null) {
            return MissingNode.getInstance();
        }
        try {
            JsonNode root = objectMapper.readTree(payload);
            return root.isTextual() ? objectMapper.readTree(root.asText()) : root;
        } catch (JsonProcessingException e) {
            return MissingNode.getInstance();
        }
    }

    // First pointer of the field that holds a usable value, or null.
    private static <T> T first(JsonNode root, ChallengeField field, boolean legacy, Function<JsonNode, T> reader) {
        for (String path : field.paths(legacy)) {
            T value = reader.apply(root.at(path));
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    // Trimmed text of a scalar; null when missing, blank or not a scalar.
    private static String text(JsonNode node) {
        if (!node.isValueNode() || node.isNull()) {
            return null;
        }
        String text = node.asText().strip();
        return text.isEmpty() ? null : text;
    }

    // A JSON number or a text holding one; null when negative, not a number
    // or too large to be one (1e999 is read as infinity).
    private static BigDecimal number(JsonNode node) {
        if (!node.isNumber() && !node.isTextual()) {
            return null;
        }
        try {
            BigDecimal value = node.isNumber() ? node.decimalValue() : new BigDecimal(node.asText().strip());
            return value.signum() < 0 ? null : value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    // A JSON boolean or a text spelling one; null otherwise.
    private static Boolean bool(JsonNode node) {
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        String text = text(node);
        if (TRUE_TEXT.equalsIgnoreCase(text)) {
            return Boolean.TRUE;
        }
        return FALSE_TEXT.equalsIgnoreCase(text) ? Boolean.FALSE : null;
    }

    private static String upperCase(String text) {
        return text == null ? null : text.toUpperCase(Locale.ROOT);
    }

    // The flag decides when the engine sends it. Without it, the attempt is
    // the last one when its number reaches the allowed ones; with neither,
    // the challenge is still open.
    private static boolean lastAttemptOf(JsonNode root, boolean legacy) {
        Boolean flag = first(root, ChallengeField.LAST_ATTEMPT, legacy, AttemptFactParser::bool);
        if (flag != null) {
            return flag;
        }
        BigDecimal attemptNumber = first(root, ChallengeField.ATTEMPT_NUMBER, legacy, AttemptFactParser::number);
        BigDecimal maxAttempts = first(root, ChallengeField.MAX_ATTEMPTS, legacy, AttemptFactParser::number);
        return attemptNumber != null && maxAttempts != null && maxAttempts.signum() > 0
                && attemptNumber.compareTo(maxAttempts) >= 0;
    }

    // An aborted attempt or an unknown status is activity without verdict.
    private static AttemptFact.Verdict verdictOf(String eventType, String status) {
        if (CHALLENGE_ABORTED.equals(eventType) || status == null) {
            return AttemptFact.Verdict.NONE;
        }
        String normalized = status.toUpperCase(Locale.ROOT);
        if (APPROVED_STATUSES.contains(normalized)) {
            return AttemptFact.Verdict.APPROVED;
        }
        if (DISAPPROVED_STATUSES.contains(normalized)) {
            return AttemptFact.Verdict.DISAPPROVED;
        }
        return AttemptFact.Verdict.NONE;
    }
}
