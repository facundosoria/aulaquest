package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Current revision and latest received status of a rectified attempt result.
 *
 * <p>When at least one revision is {@code APPLIED}, {@code resultRevision}, {@code sourceRevision},
 * {@code sourceQuality}, {@code rectifiedAt}, and {@code criteria} describe the highest applied
 * revision, while {@code status} reflects the highest received {@code source_revision}.
 *
 * <p>When revisions have been received but none is {@code APPLIED} yet (only {@code PENDING} or
 * {@code CONFLICT}), the summary describes the original result ({@code resultRevision = 1},
 * {@code sourceRevision = 1}, {@code source} set to the attempt's academic authority,
 * {@code sourceQuality = null}, {@code rectifiedAt = null}, {@code criteria = []}) alongside the
 * {@code status} of the highest received {@code source_revision}.
 *
 * @param resultRevision Motor result revision; the first result is revision one
 * @param source academic authority of the grade
 * @param sourceRevision academic revision of the authority (1 when no revision has been applied yet)
 * @param sourceQuality Motor effective grade from 0 to 100 before late policy and rounding,
 *        or null when no revision has been applied yet
 * @param rectifiedAt time the authority confirmed the current applied revision,
 *        or null when no revision has been applied yet
 * @param criteria criterion or dimension breakdown of the current applied revision,
 *        or empty when none has been applied or the revision carried no breakdown
 * @param status processing status of the highest received {@code source_revision}
 *        ({@code PENDING}, {@code APPLIED}, or {@code CONFLICT})
 * @param requiredMinimumsMet effective required minimums compliance of the current applied revision
 *        (folding overrides from earlier applied revisions), or {@code null} when no revision has been
 *        applied or no applied revision introduced a criterion-based minimum override (meaning the
 *        original attempt {@code required_minimums_met} still governs)
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Current applied revision and latest received status of a rectified attempt result")
public record AttemptRectificationSummaryResponse(
        @Schema(description = "Motor result revision; the first result is revision one")
        @JsonProperty("result_revision")
        int resultRevision,
        @Schema(description = "Academic authority of the grade, for example THEORETICAL or PRACTICAL")
        String source,
        @Schema(description = "Academic revision of the current applied grade, or 1 when none is applied yet")
        @JsonProperty("source_revision")
        int sourceRevision,
        @Schema(description = "Motor effective source grade from 0 to 100 before late policy and rounding; "
                + "null when no revision is applied yet")
        @JsonProperty("source_quality")
        BigDecimal sourceQuality,
        @Schema(description = "Time the authority confirmed the current applied revision; "
                + "null when no revision is applied yet")
        @JsonProperty("rectified_at")
        Instant rectifiedAt,
        @Schema(description = "Criterion or dimension breakdown of the current applied revision; "
                + "empty when no revision is applied or it carried no breakdown")
        List<AttemptRectifiedCriterionResponse> criteria,
        @Schema(description = "Processing status of the highest received source_revision",
                allowableValues = {"PENDING", "APPLIED", "CONFLICT"})
        String status,
        @Schema(description = "Effective required minimums compliance of the current applied revision "
                + "(with inheritance across applied revisions); null when no revision is applied or no "
                + "applied revision introduced a criterion-based minimum override",
                types = {"boolean", "null"})
        @JsonProperty("required_minimums_met")
        Boolean requiredMinimumsMet) {

    /**
     * Normalizes the criterion list so callers never observe a null list.
     */
    public AttemptRectificationSummaryResponse {
        criteria = criteria == null ? List.of() : List.copyOf(criteria);
    }

    /**
     * Backward-compatible constructor for callers without an explicit revision-derived minimums flag.
     *
     * @param revisionNumber Motor result revision
     * @param authority academic authority
     * @param authorityRevision academic revision
     * @param quality source grade
     * @param confirmedAt confirmation timestamp
     * @param breakdown criterion or dimension breakdown
     * @param receiptStatus processing status of the highest received revision
     */
    public AttemptRectificationSummaryResponse(
            int revisionNumber,
            String authority,
            int authorityRevision,
            BigDecimal quality,
            Instant confirmedAt,
            List<AttemptRectifiedCriterionResponse> breakdown,
            String receiptStatus) {
        this(revisionNumber, authority, authorityRevision, quality, confirmedAt, breakdown, receiptStatus, null);
    }

    /**
     * Backward-compatible constructor for callers without breakdown rows or explicit status.
     *
     * @param revisionNumber Motor result revision
     * @param authority academic authority
     * @param authorityRevision academic revision
     * @param quality source grade
     * @param confirmedAt confirmation timestamp
     */
    public AttemptRectificationSummaryResponse(
            int revisionNumber,
            String authority,
            int authorityRevision,
            BigDecimal quality,
            Instant confirmedAt) {
        this(revisionNumber, authority, authorityRevision, quality, confirmedAt, List.of(), "APPLIED", null);
    }
}
