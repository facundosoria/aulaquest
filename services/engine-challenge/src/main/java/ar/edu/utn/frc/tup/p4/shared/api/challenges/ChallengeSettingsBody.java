package ar.edu.utn.frc.tup.p4.shared.api.challenges;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * Configurable behavior of a challenge version (G09-HU37), sent when creating or editing a challenge
 * and returned in every challenge and version body. In a request, an absent option takes its default;
 * in a response, every option shows the value in effect. Ranges, defaults and the story that applies
 * each option are in {@code docs/G09-HU37-CONFIGURACION-DESAFIO.md}. An unset
 * time-limit action remains unset in the response; the engine applies its
 * MARK_LATE runtime fallback.
 *
 * @param latePolicy what happens to a submission after the due date
 * @param latePenaltyPercent score penalty for a late submission
 * @param timeLimitMinutes maximum attempt duration in minutes
 * @param onTimeLimit action when the time limit is reached
 * @param cooldownMinutes minimum wait between attempts in minutes
 * @param gradingMode who grades the attempts
 * @param maxScore top of the score scale
 * @param thresholdInclusive legacy field; ignored on write and true on read
 * @param scoreRounding rounding applied before the verdict
 * @param countedAttempt attempt that sets the challenge result
 * @param coins coins awarded on approval
 * @param xp experience awarded on approval
 * @param qualityVariationEnabled whether the PAR-04 quality and time variation applies
 * @param aiAdjustmentEnabled whether the PAR-05 AI bonus or penalty applies
 * @param itemsAllowed whether inventory items may be used
 * @param allowedItemEffects canonical effects (SHIELD, BOOST_XP, BOOST_COINS)
 *     or legacy aliases (ABSORB_FAILURE, XP_MULTIPLIER, COIN_MULTIPLIER);
 *     empty or null permits every effect when items are enabled
 * @param maxItemsPerAttempt maximum items reserved per attempt
 * @param llmAllowed whether the challenge admits an LLM variant
 * @param llmComplexity PAR-02 complexity of the LLM variant; an edit that omits it keeps the one
 *     configured in the version being edited, because the authoring form cannot send this option.
 *     An explicit value replaces it, one that PAR-02 no longer publishes is dropped, and
 *     llm_allowed false clears it
 * @param assessmentAiCeiling deprecated: use tutor_mode. Read as the tutor mode when tutor_mode is absent;
 *     responses mirror tutor_mode
 * @param tutorMode AI tutor type the challenge grants by default (SOCRATIC_TUTOR, ASSISTED or AGENT); requires
 *     llm_allowed true, and an absent value on an llm-allowed challenge keeps the configured one or is
 *     SOCRATIC_TUTOR
 * @param resultsVisibility when students see the score and the verdict
 * @param xpSemantics whether xp is a flat amount or a maximum scaled by the grade; omitted on edits to preserve it
 * @param correctionRelease when students see the correction of a theoretical attempt
 */
@SuppressWarnings("PMD.CommentSize") // Checkstyle requires a tag for each record component.
@Schema(description = "Configurable behavior of the challenge (G09-HU37)")
public record ChallengeSettingsBody(
        @Schema(description = "What happens to a submission after the due date",
                allowableValues = {"ACCEPT", "ACCEPT_WITH_PENALTY", "REJECT"}, defaultValue = "ACCEPT")
        @JsonProperty("late_policy")
        String latePolicy,

        @Schema(description = "Late score penalty, 1 to 100; only with ACCEPT_WITH_PENALTY")
        @JsonProperty("late_penalty_percent")
        Integer latePenaltyPercent,

        @Schema(description = "Maximum attempt duration, 1 to 10080 minutes; absent when unlimited")
        @JsonProperty("time_limit_minutes")
        Integer timeLimitMinutes,

        @Schema(description = "Action when the time limit is reached; defaults to SUBMIT for theoretical and "
                + "MARK_LATE for practical challenges",
                allowableValues = {"SUBMIT", "CLOSE", "MARK_LATE"})
        @JsonProperty("on_time_limit")
        String onTimeLimit,

        @Schema(description = "Minimum wait between attempts, 0 to 10080 minutes", defaultValue = "0")
        @JsonProperty("cooldown_minutes")
        Integer cooldownMinutes,

        @Schema(description = "Who grades the attempts",
                allowableValues = {"AUTOMATIC", "MANUAL", "MIXED"}, defaultValue = "AUTOMATIC")
        @JsonProperty("grading_mode")
        String gradingMode,

        @Schema(description = "Top of the score scale, 1 to 1000", defaultValue = "100")
        @JsonProperty("max_score")
        Integer maxScore,

        @Schema(description = "Legacy field. Ignored on write and true on read; approval_threshold is inclusive",
                defaultValue = ChallengeSettingsBody.ENABLED, deprecated = true)
        @JsonProperty("threshold_inclusive")
        Boolean thresholdInclusive,

        @Schema(description = "Rounding applied before the verdict",
                allowableValues = {"HALF_UP", "DOWN", "NONE"}, defaultValue = "HALF_UP")
        @JsonProperty("score_rounding")
        String scoreRounding,

        @Schema(description = "Attempt that sets the challenge result",
                allowableValues = {"BEST", "LAST", "FIRST_PASSED"}, defaultValue = "BEST")
        @JsonProperty("counted_attempt")
        String countedAttempt,

        @Schema(description = "Coins awarded on approval, 0 to 100000; absent uses frozen cohort PAR-03")
        Integer coins,

        @Schema(description = "Experience awarded on approval, 0 to 100000; on a proportional version it is "
                + "the maximum reached at 100% of the rubric score; automatic rubric percentages map to max_score "
                + "for grading, and manual grades use max_score to calculate XP; absent keeps the PAR-01 base")
        @JsonProperty("xp")
        Integer xp,

        @Schema(description = "Whether the PAR-04 quality and time variation applies", defaultValue = ChallengeSettingsBody.ENABLED)
        @JsonProperty("quality_variation_enabled")
        Boolean qualityVariationEnabled,

        @Schema(description = "Whether the PAR-05 AI bonus or penalty applies", defaultValue = ChallengeSettingsBody.ENABLED)
        @JsonProperty("ai_adjustment_enabled")
        Boolean aiAdjustmentEnabled,

        @Schema(description = "Whether inventory items may be used; an empty effect list permits all effects")
        @JsonProperty("items_allowed")
        Boolean itemsAllowed,

        @Schema(description = "Accepted item effects: canonical (SHIELD, BOOST_XP, BOOST_COINS) "
                + "or legacy aliases (ABSORB_FAILURE, XP_MULTIPLIER, COIN_MULTIPLIER); "
                + "empty or null permits all effects when items are enabled", nullable = true)
        @JsonProperty("allowed_item_effects")
        List<String> allowedItemEffects,

        @Schema(description = "Maximum items reserved per attempt, 0 to 3; absent for no limit")
        @JsonProperty("max_items_per_attempt")
        Integer maxItemsPerAttempt,

        @Schema(description = "Whether the challenge admits an LLM variant", defaultValue = ChallengeSettingsBody.ENABLED)
        @JsonProperty("llm_allowed")
        Boolean llmAllowed,

        @Schema(description = "PAR-02 complexity of the LLM variant; only when llm_allowed is true")
        @JsonProperty("llm_complexity")
        String llmComplexity,

        @Schema(description = "Deprecated, use tutor_mode. Accepted as the tutor mode when tutor_mode is absent; "
                + "responses mirror tutor_mode. Only when llm_allowed is true",
                allowableValues = {"SOCRATIC_TUTOR", "ASSISTED", "AGENT"}, deprecated = true)
        @JsonProperty("assessment_ai_ceiling")
        String assessmentAiCeiling,

        @Schema(description = "AI tutor type the challenge grants by default to every node that uses it; the "
                + "teacher may change it per node before any student starts. Only when llm_allowed is true. "
                + "Absent keeps the configured one (SOCRATIC_TUTOR on a new challenge); null without LLM",
                allowableValues = {"SOCRATIC_TUTOR", "ASSISTED", "AGENT"})
        @JsonProperty("tutor_mode")
        String tutorMode,

        @Schema(description = "When students see the score and the verdict; IMMEDIATE also reveals results in exam "
                + "nodes as soon as graded; AFTER_CLOSE is rejected on write because the agnostic catalog has no "
                + "close date (G09-HU39)",
                allowableValues = {"ON_CORRECTION", "IMMEDIATE"}, defaultValue = "ON_CORRECTION")
        @JsonProperty("results_visibility")
        String resultsVisibility,

        @Schema(description = "How xp is interpreted for this version; omitted on edit to preserve the current rule",
                allowableValues = {"FLAT", "MAX_PROPORTIONAL"})
        @JsonProperty("xp_semantics")
        String xpSemantics,

        @Schema(description = "When students see the correction of a theoretical attempt",
                allowableValues = {"ON_PASS", "AFTER_NODE_CLOSE", "NEVER"}, defaultValue = "ON_PASS")
        @JsonProperty("correction_release")
        String correctionRelease) {

    /** Documented default of the options that start enabled. */
    public static final String ENABLED = "true";
}
