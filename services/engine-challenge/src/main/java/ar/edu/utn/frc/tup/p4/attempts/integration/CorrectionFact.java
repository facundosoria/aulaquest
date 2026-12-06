package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import java.math.BigDecimal;
import java.util.List;

/** Provider correction with its original constraint and rubric.
 * @param status remote status
 * @param quality remote numeric quality, when completed
 * @param correctionId remote correction reference, or null
 * @param gradeRevision source revision; 1 is the first grade
 * @param requiredMinimumsMet original minimum fact; null for legacy
 * @param criteria optional practical rubric breakdown
 */
@SuppressWarnings("PMD.CommentSize")
public record CorrectionFact(String status, BigDecimal quality, String correctionId, int gradeRevision,
        Boolean requiredMinimumsMet, List<CriterionScore> criteria) {

    /** Normalizes absent values and copies the breakdown. */
    public CorrectionFact {
        correctionId = reference(correctionId);
        criteria = criteria == null ? List.of() : List.copyOf(criteria);
    }

    /** Correction without a rubric breakdown.
     * @param remoteStatus remote status
     * @param remoteQuality source grade
     * @param remoteId remote correction reference
     * @param revision source revision
     * @param minimums original optional constraint
     */
    public CorrectionFact(String remoteStatus, BigDecimal remoteQuality, String remoteId, int revision,
            Boolean minimums) {
        this(remoteStatus, remoteQuality, remoteId, revision, minimums, List.of());
    }

    /** Legacy revision without an explicit practical constraint.
     * @param remoteStatus remote status
     * @param remoteQuality source grade
     * @param remoteId remote correction reference
     * @param revision source revision
     */
    public CorrectionFact(String remoteStatus, BigDecimal remoteQuality, String remoteId, int revision) {
        this(remoteStatus, remoteQuality, remoteId, revision, null);
    }

    /** First correction with a rubric breakdown.
     * @param remoteStatus remote status
     * @param remoteQuality source grade
     * @param remoteId remote correction reference
     * @param breakdown optional practical criteria
     */
    public CorrectionFact(String remoteStatus, BigDecimal remoteQuality, String remoteId,
            List<CriterionScore> breakdown) {
        this(remoteStatus, remoteQuality, remoteId, 1, null, breakdown);
    }

    /** First correction with a remote reference.
     * @param remoteStatus remote status
     * @param remoteQuality source grade
     * @param remoteId remote correction reference
     */
    public CorrectionFact(String remoteStatus, BigDecimal remoteQuality, String remoteId) {
        this(remoteStatus, remoteQuality, remoteId, 1);
    }

    /** First correction without a remote reference.
     * @param remoteStatus remote status
     * @param remoteQuality source grade
     */
    public CorrectionFact(String remoteStatus, BigDecimal remoteQuality) {
        this(remoteStatus, remoteQuality, null);
    }

    /** Whether the source grade has been rectified.
     * @return true after a rectification
     */
    public boolean rectified() {
        return gradeRevision > 1;
    }

    private static String reference(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim();
    }
}
