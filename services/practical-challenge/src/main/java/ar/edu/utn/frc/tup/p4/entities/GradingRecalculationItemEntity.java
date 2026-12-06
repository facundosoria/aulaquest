package ar.edu.utn.frc.tup.p4.entities;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Outcome of one attempt in a bulk grade recalculation (V128). A CONFLICT becomes RESOLVED once the teacher
 * decides; the rest of the outcome is never rewritten.
 */
@Entity
@Table(name = "grading_recalculation_items")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@SuppressWarnings("PMD.CommentSize")
public class GradingRecalculationItemEntity {

    /** Status of an attempt that got a revision. */
    public static final String APPLIED = "APPLIED";

    /** Status of an attempt whose recalculated grade equals its current grade. */
    public static final String UNCHANGED = "UNCHANGED";

    /** Status of an attempt whose newest revision is manual. */
    public static final String CONFLICT = "CONFLICT";

    /** Status of an attempt that could not be recalculated. */
    public static final String SKIPPED = "SKIPPED";

    /** Status of a conflict decided by the teacher. */
    public static final String RESOLVED = "RESOLVED";

    /** Length of the status, as V128 declares it. */
    private static final int STATUS_LENGTH = 16;

    /** Length of the skip reason, as V128 declares it. */
    private static final int SKIP_REASON_LENGTH = 64;

    /** Length of the resolution, as V128 declares it. */
    private static final int RESOLUTION_LENGTH = 32;

    /** Length of the professor identifier, as V128 declares it. */
    private static final int RESOLVED_BY_LENGTH = 64;

    /** Precision of a grade, as V128 declares it. */
    private static final int QUALITY_PRECISION = 5;

    /** Decimal places of a grade, as V128 declares it. */
    private static final int QUALITY_SCALE = 2;

    /** Recalculation and attempt identities. */
    @EmbeddedId
    private GradingRecalculationItemKey key;

    /** APPLIED, UNCHANGED, CONFLICT, SKIPPED or RESOLVED. */
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private String status;

    /** Why the attempt was skipped, or null. */
    @Column(name = "skip_reason", length = SKIP_REASON_LENGTH)
    private String skipReason;

    /** The newest revision when the attempt was processed, 0 when it had no adjustment. */
    @Column(name = "base_revision")
    private Integer baseRevision;

    /** The grade the attempt had when it was processed. */
    @Column(name = "previous_quality", precision = QUALITY_PRECISION, scale = QUALITY_SCALE)
    private BigDecimal previousQuality;

    /** The recalculated grade, or null when it could not be computed. */
    @Column(name = "new_quality", precision = QUALITY_PRECISION, scale = QUALITY_SCALE)
    private BigDecimal newQuality;

    /** KEEP_MANUAL or TAKE_RECALCULATED, once a conflict is resolved. */
    @Column(name = "resolution", length = RESOLUTION_LENGTH)
    private String resolution;

    /** The professor who resolved the conflict. */
    @Column(name = "resolved_by", length = RESOLVED_BY_LENGTH)
    private String resolvedBy;

    /** When the conflict was resolved. */
    @Column(name = "resolved_at")
    private Instant resolvedAt;

    /**
     * Records the outcome of one attempt.
     * @param identity the recalculation and the attempt
     * @param outcome APPLIED, UNCHANGED, CONFLICT or SKIPPED
     * @param skip the skip reason, or null
     * @param base the newest revision when processed
     * @param previous the grade it had
     * @param next the recalculated grade, or null
     */
    public GradingRecalculationItemEntity(GradingRecalculationItemKey identity, String outcome, String skip,
            Integer base, BigDecimal previous, BigDecimal next) {
        key = identity;
        status = outcome;
        skipReason = skip;
        baseRevision = base;
        previousQuality = previous;
        newQuality = next;
    }

    /**
     * Records the decision of the teacher on a conflict.
     * @param decision KEEP_MANUAL or TAKE_RECALCULATED
     * @param professorId the professor who decided
     * @param now when the decision was taken
     */
    public void resolve(String decision, String professorId, Instant now) {
        status = RESOLVED;
        resolution = decision;
        resolvedBy = professorId;
        resolvedAt = now;
    }
}
