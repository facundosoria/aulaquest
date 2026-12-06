package ar.edu.utn.frc.tup.p4.shared.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Accounting confirmation that an attempt closure or cancellation was applied. */
@Entity
@Table(name = "attempt_liquidation_confirmation")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@SuppressWarnings("PMD.CommentSize")
public class AttemptLiquidationConfirmationEntity {

    /** Maximum length of Accounting's reason code. */
    private static final int REASON_LENGTH = 64;

    /** Accounting event identifier from the LIQUIDATION_APPLIED envelope. */
    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Outbox closure event confirmed by Accounting. */
    @Column(name = "closure_event_id", nullable = false, updatable = false)
    private UUID closureEventId;

    /** Attempt closed by the confirmed event. */
    @Column(name = "attempt_id", nullable = false, updatable = false)
    private UUID attemptId;

    /** Instant when the confirmation was recorded. */
    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    /** Signed life delta confirmed by Accounting for the initial closure, or null for legacy events. */
    @Column(name = "life_delta")
    private Integer lifeDelta;

    /** Reason reported by Accounting for the confirmed life delta, or null when omitted. */
    @Column(name = "life_reason", length = REASON_LENGTH)
    private String lifeReason;

    /** Monotonic Accounting outcome version for this attempt, or null for legacy events. */
    @Column(name = "outcome_version")
    private Integer outcomeVersion;

    /**
     * True when the confirmation was recorded by a Motor release that already understands Accounting's
     * life data (V109 onwards). A confirmation without life data and with this flag set is not historical:
     * its outcome is still to be confirmed, not unverifiable.
     */
    @Column(name = "recorded_with_life_contract", nullable = false)
    private boolean recordedWithLifeContract;

    /**
     * Creates a confirmation record with every field except the life contract marker, which stays false.
     *
     * @param confirmedEventId Accounting event identifier
     * @param confirmedClosureEventId outbox closure event identifier
     * @param confirmedAttemptId closed attempt identifier
     * @param confirmationReceivedAt instant when the confirmation was recorded
     * @param confirmedLifeDelta signed life delta confirmed by Accounting, or null
     * @param confirmedLifeReason reason reported by Accounting, or null
     * @param confirmedOutcomeVersion Accounting outcome version, or null
     */
    public AttemptLiquidationConfirmationEntity(
            UUID confirmedEventId,
            UUID confirmedClosureEventId,
            UUID confirmedAttemptId,
            Instant confirmationReceivedAt,
            Integer confirmedLifeDelta,
            String confirmedLifeReason,
            Integer confirmedOutcomeVersion) {
        this(confirmedEventId, confirmedClosureEventId, confirmedAttemptId, confirmationReceivedAt,
                confirmedLifeDelta, confirmedLifeReason, confirmedOutcomeVersion, false);
    }

    /**
     * Creates a confirmation record without an explicit life delta (legacy compatibility).
     *
     * @param confirmedEventId Accounting event identifier
     * @param confirmedClosureEventId outbox closure event identifier
     * @param confirmedAttemptId closed attempt identifier
     * @param confirmationReceivedAt instant when the confirmation was recorded
     */
    public AttemptLiquidationConfirmationEntity(
            UUID confirmedEventId,
            UUID confirmedClosureEventId,
            UUID confirmedAttemptId,
            Instant confirmationReceivedAt) {
        this(confirmedEventId, confirmedClosureEventId, confirmedAttemptId, confirmationReceivedAt, null, null, null);
    }

    /**
     * Creates a confirmation record with life delta and reason.
     *
     * @param confirmedEventId Accounting event identifier
     * @param confirmedClosureEventId outbox closure event identifier
     * @param confirmedAttemptId closed attempt identifier
     * @param confirmationReceivedAt instant when the confirmation was recorded
     * @param confirmedLifeDelta signed life delta confirmed by Accounting
     * @param confirmedLifeReason reason reported by Accounting
     */
    public AttemptLiquidationConfirmationEntity(
            UUID confirmedEventId,
            UUID confirmedClosureEventId,
            UUID confirmedAttemptId,
            Instant confirmationReceivedAt,
            Integer confirmedLifeDelta,
            String confirmedLifeReason) {
        this(confirmedEventId, confirmedClosureEventId, confirmedAttemptId,
                confirmationReceivedAt, confirmedLifeDelta, confirmedLifeReason, null);
    }
}
