package ar.edu.utn.frc.tup.p4.assessment.gap.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Append-only verdict about late data offered for a sequence gap (ING-006, CON-108). It links to
 * the gap instead of changing it, so the original detection is never erased.
 *
 * @param id reconciliation identifier
 * @param gapId gap the late data refers to
 * @param batchId batch that carried the late data
 * @param outcome result of the hash continuity check
 * @param recovered intact seq span received, or null when the data was rejected as altered
 * @param recordedAt when the server recorded the verdict
 */
@SuppressWarnings("PMD.CommentSize")
public record GapReconciliation(
        UUID id,
        UUID gapId,
        UUID batchId,
        ReconciliationOutcome outcome,
        SeqRange recovered,
        Instant recordedAt) {

    /** Validates the required fields and that an altered fill recovers nothing. */
    public GapReconciliation {
        Objects.requireNonNull(id, "id is required");
        Objects.requireNonNull(gapId, "gapId is required");
        Objects.requireNonNull(batchId, "batchId is required");
        Objects.requireNonNull(outcome, "outcome is required");
        Objects.requireNonNull(recordedAt, "recordedAt is required");
        if ((outcome == ReconciliationOutcome.REJECTED_ALTERED) != (recovered == null)) {
            throw new IllegalArgumentException("Only a rejected fill comes without a recovered range");
        }
    }

    /**
     * Creates a new reconciliation with a fresh id.
     *
     * @param gapId gap the late data refers to
     * @param batchId batch that carried the late data
     * @param outcome result of the hash continuity check
     * @param recovered intact seq span received, or null for {@link ReconciliationOutcome#REJECTED_ALTERED}
     * @param recordedAt when the server recorded the verdict
     * @return the reconciliation
     */
    public static GapReconciliation of(UUID gapId, UUID batchId, ReconciliationOutcome outcome,
            SeqRange recovered, Instant recordedAt) {
        return new GapReconciliation(UUID.randomUUID(), gapId, batchId, outcome, recovered, recordedAt);
    }
}
