package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Header of a bulk grade recalculation of one challenge row (V128). It is created RUNNING before its items and
 * completed with the outcome counts once every affected attempt is processed.
 */
@Entity
@Table(name = "grading_recalculations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class GradingRecalculationEntity {

    /** Status while the attempts are being processed. */
    public static final String RUNNING = "RUNNING";

    /** Status once every affected attempt has an outcome. */
    public static final String COMPLETED = "COMPLETED";

    /** Length of the challenge identifier, as V128 declares it. */
    private static final int CHALLENGE_ID_LENGTH = 36;

    /** Length of the professor identifier, as V128 declares it. */
    private static final int REQUESTED_BY_LENGTH = 64;

    /** Length of the reason, as V128 declares it. */
    private static final int REASON_LENGTH = 1000;

    /** Length of the status, as V128 declares it. */
    private static final int STATUS_LENGTH = 16;

    /** Stable identifier of the recalculation. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** The challenge row whose published attempts are recalculated. */
    @Column(name = "challenge_id", nullable = false, updatable = false, length = CHALLENGE_ID_LENGTH)
    private String challengeId;

    /** The plan version the attempts are recalculated with. */
    @Column(name = "plan_version_id", nullable = false, updatable = false)
    private UUID planVersionId;

    /** The professor who started the recalculation. */
    @Column(name = "requested_by", nullable = false, updatable = false, length = REQUESTED_BY_LENGTH)
    private String requestedBy;

    /** Why the grades are recalculated. */
    @Column(name = "reason", nullable = false, updatable = false, length = REASON_LENGTH)
    private String reason;

    /** RUNNING or COMPLETED. */
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private String status;

    /** Attempts selected when the recalculation started. */
    @Column(name = "affected_count", nullable = false, updatable = false)
    private int affectedCount;

    /** Attempts whose grade changed and got a revision. */
    @Column(name = "applied_count", nullable = false)
    private int appliedCount;

    /** Attempts whose recalculated grade equals the current one. */
    @Column(name = "unchanged_count", nullable = false)
    private int unchangedCount;

    /** Attempts left for a teacher decision because their newest revision is manual. */
    @Column(name = "conflict_count", nullable = false)
    private int conflictCount;

    /** Attempts that could not be recalculated. */
    @Column(name = "skipped_count", nullable = false)
    private int skippedCount;

    /** When the recalculation started. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** When the last attempt was processed, or null while running. */
    @Column(name = "finished_at")
    private Instant finishedAt;

    /**
     * Starts a recalculation.
     * @param identity the recalculation identifier
     * @param challenge the challenge row
     * @param planVersion the plan version
     * @param professor the professor who started it
     * @param text the reason, already trimmed
     * @param affected the number of affected attempts
     * @param now the start instant
     */
    public GradingRecalculationEntity(UUID identity, String challenge, UUID planVersion, String professor,
            String text, int affected, Instant now) {
        id = identity;
        challengeId = challenge;
        planVersionId = planVersion;
        requestedBy = professor;
        reason = text;
        status = RUNNING;
        affectedCount = affected;
        createdAt = now;
    }

    /**
     * Records the outcome counts and completes the header.
     * @param applied attempts that got a revision
     * @param unchanged attempts whose grade did not change
     * @param conflict attempts waiting for a teacher decision
     * @param skipped attempts that could not be recalculated
     * @param now the completion instant
     */
    public void complete(int applied, int unchanged, int conflict, int skipped, Instant now) {
        appliedCount = applied;
        unchangedCount = unchanged;
        conflictCount = conflict;
        skippedCount = skipped;
        status = COMPLETED;
        finishedAt = now;
    }
}
