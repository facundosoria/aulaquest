package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Wire shapes of the bulk grade recalculation of a challenge row (challenge-pools.md, section 7.3). Every key is
 * snake_case, so the views never mix conventions inside one object.
 */
@SuppressWarnings({"PMD.MissingStaticMethodInNonInstantiatableClass", "PMD.CommentSize"})
public final class GradingRecalculationViews {

    /** Maximum length of the reason, as the database keeps it. */
    private static final int MAX_REASON_LENGTH = 1000;

    /** Wire name of the plan version parameter, shared by the views. */
    private static final String PLAN_VERSION_ID = "plan_version_id";

    /** Holder of the nested views, never instantiated. */
    private GradingRecalculationViews() {
    }

    /**
     * Starts a recalculation.
     * @param planVersionId the active plan version to recalculate with
     * @param reason why the grades are recalculated
     */
    @Schema(name = "GradingRecalculationRequest")
    public record CreateRequest(
            @JsonProperty(PLAN_VERSION_ID) @NotNull UUID planVersionId,
            @JsonProperty("reason") @NotBlank @Size(max = MAX_REASON_LENGTH) String reason) {
    }

    /**
     * Confirms or refuses one conflict.
     * @param resolution KEEP_MANUAL or TAKE_RECALCULATED
     */
    @Schema(name = "GradingRecalculationResolutionRequest")
    public record ResolveRequest(
            @JsonProperty("resolution") @NotNull @Pattern(regexp = "KEEP_MANUAL|TAKE_RECALCULATED") String resolution) {
    }

    /**
     * What a preview answers.
     * @param challengeId the challenge row
     * @param planVersionId the plan version previewed
     * @param affectedCount the attempts a recalculation would process
     * @param compatible whether the version can recalculate every affected attempt
     * @param pinnedVersions the attempts grouped by the version they were graded with
     */
    @Schema(name = "GradingRecalculationPreview")
    public record PreviewResponse(
            @JsonProperty("challenge_id") String challengeId,
            @JsonProperty(PLAN_VERSION_ID) UUID planVersionId,
            @JsonProperty("affected_count") int affectedCount,
            @JsonProperty("compatible") boolean compatible,
            @JsonProperty("pinned_versions") List<PinnedVersionView> pinnedVersions) {
    }

    /**
     * The affected attempts graded with one original version.
     * @param planVersionId the original version
     * @param attemptCount the attempts graded with it
     * @param problems why the version cannot recalculate them, empty when compatible
     */
    @Schema(name = "GradingRecalculationPinnedVersion")
    public record PinnedVersionView(
            @JsonProperty(PLAN_VERSION_ID) UUID planVersionId,
            @JsonProperty("attempt_count") int attemptCount,
            @JsonProperty("problems") List<ProblemView> problems) {
    }

    /**
     * One reason why a version cannot recalculate attempts.
     * @param itemId the item concerned, or null for the whole plan
     * @param code the stable kind of the problem
     * @param message the explanation
     */
    @Schema(name = "GradingRecalculationProblem")
    public record ProblemView(
            @JsonProperty("item_id") String itemId,
            @JsonProperty("code") String code,
            @JsonProperty("message") String message) {
    }

    /**
     * A recalculation and its outcomes.
     * @param id the recalculation
     * @param challengeId the challenge row
     * @param planVersionId the plan version it recalculates with
     * @param requestedBy the professor who started it
     * @param reason why the grades are recalculated
     * @param status RUNNING or COMPLETED
     * @param affectedCount the attempts selected
     * @param appliedCount the attempts that got a revision
     * @param unchangedCount the attempts whose grade did not change
     * @param conflictCount the attempts waiting for a decision
     * @param skippedCount the attempts that could not be recalculated
     * @param createdAt when it started
     * @param finishedAt when it finished, or null while running
     * @param items the outcome of each attempt
     */
    @Schema(name = "GradingRecalculation")
    public record RecalculationResponse(
            @JsonProperty("id") UUID id,
            @JsonProperty("challenge_id") String challengeId,
            @JsonProperty(PLAN_VERSION_ID) UUID planVersionId,
            @JsonProperty("requested_by") String requestedBy,
            @JsonProperty("reason") String reason,
            @JsonProperty("status") String status,
            @JsonProperty("affected_count") int affectedCount,
            @JsonProperty("applied_count") int appliedCount,
            @JsonProperty("unchanged_count") int unchangedCount,
            @JsonProperty("conflict_count") int conflictCount,
            @JsonProperty("skipped_count") int skippedCount,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("finished_at") Instant finishedAt,
            @JsonProperty("items") List<OutcomeView> items) {
    }

    /**
     * The outcome of one attempt.
     * @param attemptId the attempt
     * @param status APPLIED, UNCHANGED, CONFLICT, SKIPPED or RESOLVED
     * @param skipReason why it was skipped, or null
     * @param baseRevision the newest revision when processed, 0 when it had no adjustment
     * @param previousQuality the grade it had
     * @param newQuality the recalculated grade, or null
     * @param resolution KEEP_MANUAL or TAKE_RECALCULATED once resolved
     * @param resolvedBy the professor who resolved it
     * @param resolvedAt when it was resolved
     */
    @Schema(name = "GradingRecalculationOutcome")
    public record OutcomeView(
            @JsonProperty("attempt_id") String attemptId,
            @JsonProperty("status") String status,
            @JsonProperty("skip_reason") String skipReason,
            @JsonProperty("base_revision") Integer baseRevision,
            @JsonProperty("previous_quality") BigDecimal previousQuality,
            @JsonProperty("new_quality") BigDecimal newQuality,
            @JsonProperty("resolution") String resolution,
            @JsonProperty("resolved_by") String resolvedBy,
            @JsonProperty("resolved_at") Instant resolvedAt) {
    }
}
