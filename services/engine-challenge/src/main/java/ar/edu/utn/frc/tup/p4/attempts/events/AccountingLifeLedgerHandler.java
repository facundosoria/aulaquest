package ar.edu.utn.frc.tup.p4.attempts.events;

import ar.edu.utn.frc.tup.p4.attempts.service.AccountingLifeDepletionRecorder;
import ar.edu.utn.frc.tup.p4.attempts.service.AccountingLifeHoldReleaseRecorder;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/** Turns Accounting life ledger events into depletions and records life-hold releases. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class AccountingLifeLedgerHandler {
    /** Life movement type of a failed challenge debit. */
    private static final String CHALLENGE_DEDUCT = "CHALLENGE_DEDUCT";
    /** Movement type of the compensating entry Accounting writes for a reversal. */
    private static final String LIFE_REVERSAL = "LIFE_REVERSAL";

    /** Transactional depletion persistence. */
    private final AccountingLifeDepletionRecorder depletions;
    /** Transactional life-hold release persistence. */
    private final AccountingLifeHoldReleaseRecorder holdReleases;

    /** Creates the handler.
     * @param depletionRecorder depletion use case
     * @param holdReleaseRecorder life-hold release use case
     */
    public AccountingLifeLedgerHandler(AccountingLifeDepletionRecorder depletionRecorder,
            AccountingLifeHoldReleaseRecorder holdReleaseRecorder) {
        depletions = depletionRecorder;
        holdReleases = holdReleaseRecorder;
    }

    /** Records a challenge debit to zero lives or its reversal.
     * @param event parsed envelope
     * @param type {@code LIFE_DEBITED} or {@code LIFE_MOVEMENT_REVERSED}
     * @param eventId Accounting event identity
     * @param payload event payload
     * @param organizations organization check of the named attempt
     */
    public void handle(JsonNode event, String type, UUID eventId, JsonNode payload,
            EventOrganizationGuard organizations) {
        boolean debit = AccountingRejectionListener.LIFE_DEBITED.equals(type);
        String movement = payload.path("movement_type").asText();
        if (debit ? !CHALLENGE_DEDUCT.equals(movement) || currentLives(payload) != 0
                : !LIFE_REVERSAL.equals(movement)) {
            return;
        }
        UUID attemptId = UUID.fromString(payload.path("source_reference_id").asText());
        organizations.requireAttempt(event, attemptId);
        if (!debit) {
            depletions.recordReversal(attemptId);
            return;
        }
        // The payload has no ledger time: the envelope timestamp orders them.
        depletions.recordDepletion(eventId, attemptId, UUID.fromString(payload.path("student_id").asText()),
                UUID.fromString(payload.path("course_id").asText()), timestamp(event));
    }

    /** Records a {@code LIFE_HOLD_RELEASED} event. It is not a correlated outcome: it carries no
     * correlation id because nobody requested it, and it names the attempt as challenge_id, the
     * name Motor sends for its attempt id on every reservation.
     * @param event parsed envelope
     * @param eventId Accounting event identity
     * @param payload event payload
     * @param organizations organization check of the named attempt
     */
    public void recordHoldRelease(JsonNode event, UUID eventId, JsonNode payload,
            EventOrganizationGuard organizations) {
        UUID attemptId = UUID.fromString(payload.path("challenge_id").asText());
        String lifeHoldId = AccountingRejectionListener.requiredText(payload, "life_hold_id");
        String releaseReason = AccountingRejectionListener.requiredText(payload, "release_reason");
        Instant releasedAt = releasedAt(AccountingRejectionListener.requiredText(payload, "released_at"));
        organizations.requireAttempt(event, attemptId);
        holdReleases.record(eventId, attemptId, lifeHoldId, releaseReason, releasedAt);
    }

    // A malformed instant is a permanent fault like any other bad field, but
    // DateTimeParseException extends DateTimeException, not IllegalArgumentException:
    // without this it escapes the catch in onMessage, the Kafka error handler
    // retries it forever, and it blocks the LIQUIDATION_* sharing the partition.
    private static Instant releasedAt(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException malformed) {
            throw new IllegalArgumentException("released_at is not an ISO-8601 instant", malformed);
        }
    }

    private static Instant timestamp(JsonNode event) {
        try {
            return Instant.parse(event.path("timestamp").asText());
        } catch (DateTimeParseException malformed) {
            throw new IllegalArgumentException("timestamp must be an ISO-8601 instant", malformed);
        }
    }

    private static int currentLives(JsonNode payload) {
        JsonNode value = payload.path("current_lives");
        if (!value.isIntegralNumber()) {
            throw new IllegalArgumentException("current_lives must be an integer");
        }
        return value.asInt();
    }
}
