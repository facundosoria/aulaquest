package ar.edu.utn.frc.tup.p4.reporting.services.lives;

import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.entities.LivesBalanceSource;
import ar.edu.utn.frc.tup.p4.reporting.entities.StudentLivesBalance;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.EnvelopeProjection;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;

// Payload of LifeCreditedPayload / LifeDebitedPayload in tpi-accounting: the
// wire is snake_case since tpi-accounting#267; the camelCase names of the
// Skill Hub contract (accounting-service-kafka-contract v3) are read too.
// current_lives is the balance after the movement: it is copied, never added
// up (lives_awarded may be 0). The envelope timestamp orders the movements of
// one account, which T08 already publishes in order (key studentId:courseId);
// one dated beyond the clock tolerance would block every later movement, so
// it is invalid.
/**
 * Projects LIFE_CREDITED and LIFE_DEBITED of accounting-service (T08) into the
 * current lives of the students (V51).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StudentLivesEventProjection implements EnvelopeProjection {

    /** Credit of lives: initial, recovery or purchase. */
    static final String LIFE_CREDITED = "LIFE_CREDITED";

    /** Debit of a life by a failed challenge. */
    static final String LIFE_DEBITED = "LIFE_DEBITED";

    /** Event types this projection reads. */
    static final Set<String> EVENT_TYPES = Set.of(LIFE_CREDITED, LIFE_DEBITED);

    /** An event dated later than now plus this is invalid. */
    static final Duration MAX_EVENT_CLOCK_SKEW = Duration.ofMinutes(5);

    /** Writer of the balances. */
    private final StudentLivesBalanceStore store;

    /** Source of the current instant. */
    private final Clock clock;

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean handles(String eventType) {
        return EVENT_TYPES.contains(eventType);
    }

    /**
     * Checks ids, current_lives and timestamp; it writes nothing and only
     * logs at debug (the ingestor logs the dead-lettering).
     *
     * @param envelope the envelope read from the record
     * @return false when the event must be dead-lettered
     */
    @Override
    public boolean isUsable(EventEnvelope<JsonNode> envelope) {
        return balanceOf(envelope).isPresent();
    }

    /**
     * Copies the balance of the movement unless a later event is stored.
     *
     * @param envelope the accepted envelope, already checked usable
     */
    @Override
    public void project(EventEnvelope<JsonNode> envelope) {
        balanceOf(envelope).ifPresent(balance -> {
            if (!store.applyEvent(balance)) {
                log.info("{} eventId={} is older than the stored lives of course {}: ignored",
                        envelope.eventType(), envelope.eventId(), balance.getCourseId());
            }
        });
    }

    /**
     * Reads the balance of the event, when every field is usable.
     *
     * @param envelope the envelope read from the record
     * @return the EVENT balance, or empty when unusable
     */
    private Optional<StudentLivesBalance> balanceOf(EventEnvelope<JsonNode> envelope) {
        Instant timestamp = envelope.timestamp();
        if (timestamp == null || timestamp.isAfter(clock.instant().plus(MAX_EVENT_CLOCK_SKEW))) {
            log.debug("{} eventId={} has no timestamp or one ahead of the clock: it cannot be ordered",
                    envelope.eventType(), envelope.eventId());
            return Optional.empty();
        }
        JsonNode payload = envelope.payload();
        Optional<String> courseId = id(payload, "course_id", "courseId").filter(LivesIds::isValidCourse);
        Optional<String> studentId = id(payload, "student_id", "studentId");
        Optional<Integer> currentLives = lives(payload);
        if (courseId.isEmpty() || studentId.isEmpty() || currentLives.isEmpty()) {
            log.debug("{} eventId={} without a valid course_id, student_id or current_lives",
                    envelope.eventType(), envelope.eventId());
            return Optional.empty();
        }
        OffsetDateTime asOf = OffsetDateTime.ofInstant(timestamp, ZoneOffset.UTC);
        return Optional.of(new StudentLivesBalance(courseId.get(), studentId.get(), currentLives.get(),
                LivesBalanceSource.EVENT, asOf, envelope.eventId().toString(), asOf));
    }

    /**
     * Reads an id of the payload: text matching the strict id pattern.
     *
     * @param payload the event payload
     * @param wireName snake_case name of the field
     * @param legacyName camelCase name of the field
     * @return the id as received, or empty when unusable
     */
    private static Optional<String> id(JsonNode payload, String wireName, String legacyName) {
        JsonNode node = field(payload, wireName, legacyName);
        if (node == null || !node.isTextual() || !LivesIds.isValid(node.asText())) {
            return Optional.empty();
        }
        return Optional.of(node.asText());
    }

    /**
     * Reads current_lives: a JSON integer from zero to the int bound.
     *
     * @param payload the event payload
     * @return the lives, or empty when unusable
     */
    private static Optional<Integer> lives(JsonNode payload) {
        JsonNode node = field(payload, "current_lives", "currentLives");
        if (node == null || !node.isIntegralNumber() || !node.canConvertToInt() || node.intValue() < 0) {
            return Optional.empty();
        }
        return Optional.of(node.intValue());
    }

    /**
     * Field by its wire name, or by its legacy name when missing.
     *
     * @param payload the event payload, possibly null
     * @param wireName snake_case name
     * @param legacyName camelCase name
     * @return the field, or null when neither name is present
     */
    private static JsonNode field(JsonNode payload, String wireName, String legacyName) {
        if (payload == null || !payload.isObject()) {
            return null;
        }
        JsonNode node = payload.get(wireName);
        if (node == null || node.isNull()) {
            node = payload.get(legacyName);
        }
        return node == null || node.isNull() ? null : node;
    }
}
