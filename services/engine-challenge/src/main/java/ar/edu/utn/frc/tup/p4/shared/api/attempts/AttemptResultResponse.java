package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptProvisioningPhase;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.RewardSuppressionReason;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Result of a single attempt consulted by the student or an authorized professor (G09-HU29).
 *
 * <p>When the attempt is still under correction, {@code score}, {@code verdict},
 * {@code coins} and {@code experience} are {@code null}.
 *
 * @param attemptId attempt identifier
 * @param challengeId challenge being attempted
 * @param studentId student who owns the attempt
 * @param courseId course context for the attempt
 * @param attemptNumber sequential attempt number; null for RECOVERY and LLM attempts
 * @param category attempt origin category
 * @param status current lifecycle status
 * @param startedAt when the attempt was opened
 * @param submittedAt when the student delivered the resolution; null if not yet submitted
 * @param completedAt when the attempt was finally closed; null if still open
 * @param resolutionDurationSeconds frozen server-side resolution time; null if not submitted
 * @param score raw score from the corrector; null while correction is pending
 * @param verdict academic verdict; null while correction is pending
 * @param coins coins awarded by the engine; null while correction is pending
 * @param experience experience points awarded by the engine; null while correction is pending
 * @param maxExperience top of the experience scale of the pinned version; null when it cannot be resolved
 * @param approvalThreshold approval threshold of the pinned version, already resolved to its default
 * @param maxScore top of the score scale of the pinned version
 * @param thresholdInclusive current threshold rule; does not recalculate an older verdict
 * @param requiredMinimumsMet whether every criterion minimum was met; null when hidden or not recorded
 * @param closureReason exceptional closure reason; null for normal closure
 * @param correctionDeadline UTC deadline for theoretical correction; null when not submitted
 * @param correctionId Tema 05 correction that set the result; null for theoretical, historical or hidden results
 * @param countedScore score that counts, named as progress names it
 * @param nodeId roadmap node the attempt was opened from; null when opened without a node
 * @param rectification revision of a rectified result; null when never rectified or hidden
 * @param criteria original rubric breakdown; empty when absent or hidden
 * @param experienceBreakdown rows and modifiers that explain the awarded experience; null when not recorded
 * @param streaks streak counters and bonuses awarded at closure; null when absent or hidden
 * @param reservedItems items Accounting reserved for the attempt (issue #407); empty when none was reserved
 * @param consumedItemIds item instances that lost a use when Accounting settled the attempt (issue #476);
 *     empty while the attempt is open or when it closed without a verdict; null while the result is hidden
 * @param provisioningPhase truthful pending or technical-cancellation phase, or null when not applicable
 * @param timeLimitMinutes effective timer frozen at opening (issue #491): the node timer when the node set
 *     one, otherwise the pinned version timer; null without a timer, even when the challenge has a due date
 * @param lifeAtStake whether the closure would discount a life on a failure (issue #491): a life hold on an
 *     attempt that is not an exam, LLM or RECOVERY; false while the attempt is still being opened
 * @param accountingSettlement newest Accounting liquidation confirmation (issue #491); null when none arrived
 * @param accountingRejection newest Accounting liquidation rejection (issue #491); null when none arrived or
 *     while the result is hidden, because its reason can reveal a pass
 * @param rewardsSuppressionReason why the attempt earns no coins or experience although the student already
 *     holds the reward of the challenge; null when rewards were not suppressed or while the result is hidden
 * @param workspacePreparationError latest stable practical workspace provisioning error code, or null
 * @param workspacePreparationHttpStatus HTTP status of the Tema 05 refusal behind that code, or null
 */
@SuppressWarnings("PMD.CommentSize")
@Schema(description = "Result of a single challenge attempt (G09-HU29)")
public record AttemptResultResponse(
        @Schema(description = "Attempt identifier")
        @JsonProperty("attempt_id")
        UUID attemptId,

        @Schema(description = "Challenge being attempted")
        @JsonProperty("challenge_id")
        UUID challengeId,

        @Schema(description = "Student who owns the attempt")
        @JsonProperty("student_id")
        UUID studentId,

        @Schema(description = "Course context for the attempt")
        @JsonProperty("course_id")
        UUID courseId,

        @Schema(description = "Sequential attempt number; null for RECOVERY and LLM attempts")
        @JsonProperty("attempt_number")
        Integer attemptNumber,

        @Schema(description = "Attempt origin category")
        ChallengeCategory category,

        @Schema(description = "Current lifecycle status")
        AttemptStatus status,

        @Schema(description = "When the attempt was opened")
        @JsonProperty("started_at")
        LocalDateTime startedAt,

        @Schema(description = "When the student delivered the resolution; null if not yet submitted")
        @JsonProperty("submitted_at")
        LocalDateTime submittedAt,

        @Schema(description = "When the attempt was finally closed; null if still open")
        @JsonProperty("completed_at")
        LocalDateTime completedAt,

        @Schema(description = "Frozen server-side resolution duration in seconds; null if not submitted")
        @JsonProperty("resolution_duration_seconds")
        Long resolutionDurationSeconds,

        @Schema(description = "Raw score from the corrector; null while correction is pending")
        BigDecimal score,

        @Schema(description = "Academic verdict; null while correction is pending")
        AcademicResultStatus verdict,

        @Schema(description = "Coins awarded; null while correction is pending, zero is a calculated value")
        BigDecimal coins,

        @Schema(description = "Experience points awarded; null while correction is pending")
        Integer experience,

        @Schema(description = "Top of the experience scale of the pinned version; null when it cannot be resolved")
        @JsonProperty("max_experience")
        Integer maxExperience,

        @Schema(description = "Approval threshold of the pinned version, already resolved to its default")
        @JsonProperty("approval_threshold")
        Integer approvalThreshold,

        @Schema(description = "Top of the score scale of the pinned version")
        @JsonProperty("max_score")
        Integer maxScore,

        @Schema(description = "Current threshold rule, always inclusive. Older verdicts are not recalculated")
        @JsonProperty("threshold_inclusive")
        Boolean thresholdInclusive,

        @Schema(description = "Whether every criterion minimum was met; null when hidden or not recorded")
        @JsonProperty("required_minimums_met")
        Boolean requiredMinimumsMet,

        @Schema(description = "Exceptional closure reason; null for normal closure")
        @JsonProperty("closure_reason")
        String closureReason,

        @Schema(description = "UTC deadline for theoretical correction; present only when SUBMITTED, null otherwise")
        @JsonProperty("correction_deadline")
        Instant correctionDeadline,

        @Schema(description = "Tema 05 correction that set the result (#316); null for theoretical attempts, "
                + "attempts corrected before it was recorded, or while the result is hidden")
        @JsonProperty("correction_id")
        String correctionId,

        @Schema(description = "Score that counts, equal to the raw score (#316); the same name progress uses. "
                + "Null while the score is pending, hidden, or the attempt closed exceptionally")
        @JsonProperty("counted_score")
        BigDecimal countedScore,

        @Schema(description = "Roadmap node the attempt was opened from (#316); with course_id and challenge_id "
                + "it resolves the counted attempt of the node. Null for attempts opened without a node")
        @JsonProperty("node_id")
        UUID nodeId,

        @Schema(description = "Revision the current result comes from; null when the result was never "
                + "rectified or while it is hidden")
        AttemptRectificationSummaryResponse rectification,

        @Schema(description = "Original correction rubric breakdown: percentages from 0 to 100, ordered by "
                + "criterion_id, not the final or rectified grade. Empty when absent or hidden")
        List<AttemptCriterionResponse> criteria,

        @Schema(description = "Desglose de la experiencia: filas de rubrica y modificadores. Limitado a la "
                + "misma regla de visibilidad que la nota. Null cuando el intento cerro antes de registrarlo")
        @JsonProperty("experience_breakdown")
        ExperienceBreakdownResponse experienceBreakdown,

        @Schema(description = "Rachas y bonos alcanzados por el intento al momento del cierre")
        @JsonProperty("streaks")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AttemptStreaksResponse streaks,

        @Schema(description = "Items Accounting reserved for the attempt, with their effect (#407). Empty when "
                + "the attempt started without items or none was available")
        @JsonProperty("reserved_items")
        List<ReservedItemResponse> reservedItems,

        @Schema(description = "Item instances that lost a use when Accounting settled the attempt, following "
                + "its settlement rules (#476) so the summary does not wait for it: a shield only counts on a "
                + "failure with a life at stake, and an attempt closed without a verdict consumes nothing. "
                + "Empty while open. Null while the result is hidden from the student, like the verdict, "
                + "because a spent shield reveals a failure")
        @JsonProperty("consumed_item_ids")
        List<UUID> consumedItemIds,

        @Schema(description = "Truthful pending or technical-cancellation phase; null when not applicable")
        @JsonProperty("provisioning_phase")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        AttemptProvisioningPhase provisioningPhase,

        @Schema(description = "Effective timer frozen at opening (#491): the node timer when the node set one, "
                + "otherwise the pinned version timer. Null without a timer; the challenge due date is not "
                + "included, unlike expires_at")
        @JsonProperty("time_limit_minutes")
        Integer timeLimitMinutes,

        @Schema(description = "Whether the attempt has a life at stake (#491), with the closure's rule: a life "
                + "hold on an attempt that is not an exam, LLM or RECOVERY. False while the attempt is still "
                + "being opened. Not hidden with the verdict: it is known before the attempt starts")
        @JsonProperty("life_at_stake")
        Boolean lifeAtStake,

        @Schema(description = "Newest Accounting liquidation confirmation (#491), the same value as the attempt "
                + "detail. Present after LIQUIDATION_APPLIED even when no coins or lives moved; null otherwise")
        @JsonProperty("accounting_settlement")
        AttemptLiquidationConfirmationResponse accountingSettlement,

        @Schema(description = "Newest Accounting liquidation rejection (#491), the same value as the attempt "
                + "detail. Present after LIQUIDATION_REJECTED; null otherwise. Null while the result is hidden "
                + "from the student, like the verdict, because a rejection over the awarded coins reveals a pass")
        @JsonProperty("accounting_rejection")
        AttemptLiquidationRejectionResponse accountingRejection,

        @Schema(description = "Why the attempt earns no coins or experience: ALREADY_APPROVED when the student "
                + "already holds a definitive approval of the challenge. Null when rewards were not suppressed "
                + "or while the result is hidden from the student")
        @JsonProperty("rewards_suppression_reason")
        RewardSuppressionReason rewardsSuppressionReason,

        @Schema(description = "Latest stable practical workspace provisioning error code, the same value as the "
                + "attempt detail; omitted when null")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("workspace_preparation_error")
        String workspacePreparationError,

        @Schema(description = "HTTP status of the Tema 05 problem behind workspace_preparation_error, when it was "
                + "a 4xx refusal; omitted when null")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("workspace_preparation_http_status")
        Integer workspacePreparationHttpStatus
) {
}
