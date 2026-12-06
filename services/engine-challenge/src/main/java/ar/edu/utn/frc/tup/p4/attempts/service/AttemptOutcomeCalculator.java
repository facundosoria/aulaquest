package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.ItemEffect;
import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.model.LlmComplexity;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAdjustment;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceAward;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceGrade;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.ExperienceInput;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.PenaltyHistory;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.RetryPenaltyPolicy;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import ar.edu.utn.frc.tup.p4.attempts.service.experience.ExperienceEngine;
import ar.edu.utn.frc.tup.p4.attempts.service.experience.ExperienceStreaks;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.XpSemantics;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;

/** Shared academic and reward calculation for first closures and later grade revisions. */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptOutcomeCalculator {
    /** Canonical maximum reported by the automatic correctors (Teoricos and Practical). */
    private static final int RUBRIC_PERCENTAGE_MAXIMUM = 100;

    /** Precision retained when mapping a challenge score back to its rubric percentage for XP. */
    private static final int XP_PERCENTAGE_SCALE = 8;
    /** Existing academic and reward rules used by the first correction. */
    private final AttemptRewardRules rules;
    /** Frozen retry penalty inputs; without them no penalty applies. */
    private FrozenRetryPenalty frozenPenalties;

    /** Sets the frozen retry penalty read at closure, preview and rectification.
     * @param penalties frozen retry penalty inputs
     */
    @Autowired
    public void setFrozenPenalties(FrozenRetryPenalty penalties) {
        frozenPenalties = penalties;
    }

    /** Values calculated for a complete replacement source grade.
     * @param effectiveScore Motor score after late policy and rounding
     * @param verdict academic result
     * @param coins awarded coins
     * @param experience awarded experience
     * @param experienceBreakdown rows and modifiers that explain the awarded experience
     */
    public record Outcome(BigDecimal effectiveScore, AcademicResultStatus verdict,
                          BigDecimal coins, int experience, ExperienceBreakdown experienceBreakdown) {
        /** Removes rewards while retaining the academic result.
         * @return the same grade and verdict with no awards
         */
        public Outcome withoutRewards() {
            return new Outcome(effectiveScore, verdict, BigDecimal.ZERO.setScale(2),
                    0, ExperienceBreakdown.none());
        }

        /** Reproduces a stored failure at the threshold when validating a revision baseline.
         * A legacy version could fail a grade equal to the threshold. Compilation failures can
         * also keep a zero score without passing even when the threshold is zero.
         * @param attempt attempt holding the original correction facts
         * @param version pinned academic version
         * @param stored result that the baseline must reproduce
         * @return baseline with the stored boundary failure when applicable
         */
        Outcome withStoredBoundaryFailure(AttemptEntity attempt, ChallengeVersionEntity version,
                                         AttemptResultEntity stored) {
            boolean legacyThreshold = !Boolean.TRUE.equals(version.getThresholdInclusive());
            boolean compilationFailure = AttemptFactTransitions.NO_COMPILE.equals(attempt.getPracticalCorrectionReason());
            int minimum = AttemptGradingPolicy.resolvedThreshold(version.getApprovalThreshold());
            if (verdict == AcademicResultStatus.PASSED && stored.getStatus() == AcademicResultStatus.FAILED
                    && (legacyThreshold || compilationFailure)
                    && effectiveScore.compareTo(BigDecimal.valueOf(minimum)) == 0) {
                return new Outcome(effectiveScore, AcademicResultStatus.FAILED,
                        BigDecimal.ZERO.setScale(2), 0, ExperienceBreakdown.none());
            }
            return this;
        }
    }

    /** Academic grade before rewards are finalized.
     * @param effectiveScore score after late policy and rounding
     * @param verdict academic result
     * @param correctedScore score after late policy and before rounding
     * @param latePenaltyApplied whether the late policy changed the source grade
     */
    public record Grade(BigDecimal effectiveScore, AcademicResultStatus verdict,
                        BigDecimal correctedScore, boolean latePenaltyApplied) {
    }

    /** Facts needed when awards become final.
     * @param effectiveScore Motor score after late policy and rounding
     * @param verdict academic result
     * @param aiUsageScore effective AI input, when known
     * @param snapshotCoins frozen default coin amount
     * @param correctionComplexity original correction complexity
     */
    public record RewardInput(BigDecimal effectiveScore, AcademicResultStatus verdict,
                              BigDecimal aiUsageScore, int snapshotCoins, String correctionComplexity) {

    }

    /** Replacement source grade of a later revision, with the facts the reward rule needs.
     * @param sourceQuality replacement corrector grade from 0 to 100
     * @param aiUsageScore original AI usage, when known
     * @param snapshotCoins frozen default coin amount
     * @param shares rubric contributions used to split the award, empty when none are known
     * @param minimumsWaived the revision waives the failed required minimums, so the verdict comes from the grade
     * @param requiredMinimumsMetOverride optional revision-level minimums compliance override, or null to use attempt
     */
    public record RevisionInput(BigDecimal sourceQuality, BigDecimal aiUsageScore, int snapshotCoins,
                                List<ExperienceBreakdown.CriterionShare> shares, boolean minimumsWaived,
                                Boolean requiredMinimumsMetOverride) {
        /** Builds an input for a revision that keeps the required minimums veto.
         * @param quality replacement corrector grade from 0 to 100
         * @param aiUsage original AI usage, when known
         * @param coins frozen default coin amount
         * @param criterionShares rubric contributions used to split the award, empty when none are known
         */
        public RevisionInput(BigDecimal quality, BigDecimal aiUsage, int coins,
                             List<ExperienceBreakdown.CriterionShare> criterionShares) {
            this(quality, aiUsage, coins, criterionShares, false, null);
        }

        /** Builds an input for a revision using the attempt's original required minimums flag.
         * @param quality replacement corrector grade from 0 to 100
         * @param aiUsage original AI usage, when known
         * @param coins frozen default coin amount
         * @param criterionShares rubric contributions used to split the award, empty when none are known
         * @param waived the revision waives the failed required minimums
         */
        public RevisionInput(BigDecimal quality, BigDecimal aiUsage, int coins,
                             List<ExperienceBreakdown.CriterionShare> criterionShares, boolean waived) {
            this(quality, aiUsage, coins, criterionShares, waived, null);
        }
    }

    /** Applies the pinned academic rules to the source grade.
     * @param attempt attempt facts
     * @param version pinned academic version
     * @param settings pinned settings
     * @param sourceQuality raw grade, possibly absent in a legacy callback
     * @return effective score, verdict, and late policy information
     */
    public Grade grade(AttemptEntity attempt, ChallengeVersionEntity version,
                       ChallengeSettings settings, BigDecimal sourceQuality) {
        return grade(attempt, version, settings, sourceQuality, false);
    }

    /** Applies the pinned academic rules to the source grade, optionally without the required minimums veto.
     * A waiver only matters for an attempt that failed its minimums: the verdict then comes from the grade alone.
     * @param attempt attempt facts
     * @param version pinned academic version
     * @param settings pinned settings
     * @param sourceQuality raw grade, possibly absent in a legacy callback
     * @param minimumsWaived the source waived the failed required minimums for this grade
     * @return effective score, verdict, and late policy information
     */
    public Grade grade(AttemptEntity attempt, ChallengeVersionEntity version,
                       ChallengeSettings settings, BigDecimal sourceQuality, boolean minimumsWaived) {
        return grade(attempt, version, settings, sourceQuality, minimumsWaived, null);
    }

    /** Applies the pinned academic rules to the source grade with an optional revision minimums override.
     * @param attempt attempt facts
     * @param version pinned academic version
     * @param settings pinned settings
     * @param sourceQuality raw grade, possibly absent in a legacy callback
     * @param minimumsWaived the source waived the failed required minimums for this grade
     * @param requiredMinimumsMetOverride revision-level minimums compliance, or null to use the attempt's flag
     * @return effective score, verdict, and late policy information
     */
    public Grade grade(AttemptEntity attempt, ChallengeVersionEntity version,
                       ChallengeSettings settings, BigDecimal sourceQuality, boolean minimumsWaived,
                       Boolean requiredMinimumsMetOverride) {
        LocalDateTime deadline = AttemptExpirationPolicy.effectiveEnd(attempt.getExpiresAt(), attempt, version);
        BigDecimal corrected = LateDeliveryPolicy.applyLatePenalty(sourceQuality, attempt.getIsLate(),
                attempt.getSubmittedAt(), deadline, settings.latePolicy(), settings.latePenaltyPercent());
        boolean penalized = corrected != null && corrected.compareTo(sourceQuality) != 0;
        BigDecimal effectiveScore = rules.roundedScore(corrected, settings.scoreRounding());
        AcademicResultStatus verdict = corrected == null ? AcademicResultStatus.FAILED
                : AttemptGradingPolicy.verdict(effectiveScore, version.getApprovalThreshold());
        Boolean effectiveMinimumsMet = requiredMinimumsMetOverride != null
                ? requiredMinimumsMetOverride : attempt.getRequiredMinimumsMet();
        if (!minimumsWaived && Boolean.FALSE.equals(effectiveMinimumsMet)) {
            verdict = AcademicResultStatus.FAILED;
        }
        return new Grade(effectiveScore, verdict, corrected, penalized);
    }

    /** Maps an automatic corrector grade onto the pinned academic score scale.
     * The automatic sources always report 0 to 100, so this translation does not depend on the reward semantics.
     * Division by 100 is exact for BigDecimal because its decimal expansion always terminates.
     * A null grade or null settings are returned unchanged: a callback without a score keeps its legacy
     * zero/FAILED treatment, and a partial score whose pinned version is unavailable keeps its raw value.
     * @param rubricPercentage corrector grade from 0 to 100, or null when the corrector sent none
     * @param settings pinned challenge settings, or null when the pinned version is unavailable
     * @return score on the challenge scale, used for verdict and persistence
     */
    public BigDecimal challengeScoreFromRubricPercentage(BigDecimal rubricPercentage, ChallengeSettings settings) {
        if (rubricPercentage == null || settings == null) {
            return rubricPercentage;
        }
        int maxScore = configuredMaximum(settings);
        return rubricPercentage.multiply(BigDecimal.valueOf(maxScore))
                .divide(BigDecimal.valueOf(RUBRIC_PERCENTAGE_MAXIMUM));
    }

    /** Maps a challenge-scale grade to the percentage used by proportional XP.
     * @param challengeScore score after challenge rounding and late policy
     * @param settings pinned challenge settings
     * @return percentage of the challenge score maximum
     */
    public BigDecimal rubricPercentageForChallengeScore(BigDecimal challengeScore, ChallengeSettings settings) {
        int maxScore = configuredMaximum(settings);
        return challengeScore.multiply(BigDecimal.valueOf(RUBRIC_PERCENTAGE_MAXIMUM))
                .divide(BigDecimal.valueOf(maxScore), XP_PERCENTAGE_SCALE, RoundingMode.DOWN);
    }

    private static int configuredMaximum(ChallengeSettings settings) {
        return settings.maxScore() == null || settings.maxScore() <= 0
                ? RUBRIC_PERCENTAGE_MAXIMUM : settings.maxScore();
    }

    /** Top of the score scale of the pinned settings.
     * @param settings pinned challenge settings
     * @return configured maximum, or 100 when the version configures none
     */
    public int scoreScale(ChallengeSettings settings) {
        return configuredMaximum(settings);
    }

    /** Top of the experience scale of the pinned version.
     *
     * <p>MAX_PROPORTIONAL uses the configured {@code xp}. FLAT, including a missing marker,
     * uses the frozen PAR-01 difficulty or PAR-02 complexity maximum, even when xp is populated.
     *
     * @param attempt attempt facts
     * @param version pinned academic version
     * @param settings pinned challenge settings
     * @param parameters reward parameters captured on opening
     * @return configured or frozen maximum experience
     */
    public int experienceMaximum(AttemptEntity attempt, ChallengeVersionEntity version,
                                 ChallengeSettings settings, AttemptRewardParametersSnapshot parameters) {
        if (usesConfiguredExperienceMaximum(version)) {
            if (settings.xp() == null || settings.xp() < 0) {
                throw ValidationException.invalidValue(
                        "MAX_PROPORTIONAL requires a non-negative configured xp", "xp", settings.xp());
            }
            return settings.xp();
        }
        LlmComplexity complexity = LlmComplexity.resolve(settings.llmComplexity(),
                attempt.getCorrectionComplexity(), version.getDifficulty());
        return rules.difficultyMaximum(parameters, attempt.getCategory(), version.getDifficulty(), complexity,
                attempt.getNodeDifficulty());
    }

    /** Rounds a partial score that is recorded after exceptional closure, without changing its verdict.
     * @param score partial source score
     * @param settings pinned challenge settings, if available
     * @return rounded partial score
     */
    public BigDecimal roundedPartialScore(BigDecimal score, ChallengeSettings settings) {
        return rules.roundedScore(score, settings == null ? null : settings.scoreRounding());
    }

    /** Whether the maximum comes from configured XP rather than frozen course parameters.
     * @param version pinned academic version
     * @return true when the version uses {@link XpSemantics#MAX_PROPORTIONAL}
     */
    public boolean usesConfiguredExperienceMaximum(ChallengeVersionEntity version) {
        // The attempt pins this immutable challenge_version row; xp and its semantic marker
        // are read from that snapshot at closure, so later edits cannot change its reward rule.
        return XpSemantics.fromStored(version.getXpSemantics()) == XpSemantics.MAX_PROPORTIONAL;
    }

    /** Calculates score-proportional awards with PAR-05 and a shared final cap.
     * Both semantics use the same formula; only the source of the maximum differs.
     * @param attempt attempt facts
     * @param version pinned academic version
     * @param settings pinned settings
     * @param parameters reward parameters captured on opening
     * @param input effective grade and reward-specific inputs
     * @return effective score, verdict, and awards
     */
    public Outcome rewards(AttemptEntity attempt, ChallengeVersionEntity version, ChallengeSettings settings,
                           AttemptRewardParametersSnapshot parameters, RewardInput input) {
        return rewards(attempt, version, settings, parameters, input, List.of());
    }

    /** Calculates score-proportional awards and the breakdown that explains them.
     * @param attempt attempt facts
     * @param version pinned academic version
     * @param settings pinned settings
     * @param parameters reward parameters captured on opening
     * @param input effective grade and reward-specific inputs
     * @param shares rubric contributions used to split the award, empty when none are known
     * @return effective score, verdict, awards, and the experience breakdown
     */
    public Outcome rewards(AttemptEntity attempt, ChallengeVersionEntity version, ChallengeSettings settings,
                           AttemptRewardParametersSnapshot parameters, RewardInput input,
                           List<ExperienceBreakdown.CriterionShare> shares) {
        if (attempt.isRewardsSuppressed() || input.verdict() != AcademicResultStatus.PASSED
                || attempt.getCategory() == ChallengeCategory.RECOVERY) {
            return new Outcome(input.effectiveScore(), input.verdict(), BigDecimal.ZERO.setScale(2),
                    0, ExperienceBreakdown.none());
        }
        List<ReservedItemSnapshot> effects = rewardItems(attempt);
        BigDecimal awardedCoins = rules.coins(input.verdict(), settings, input.snapshotCoins(),
                attempt.getCategory(), effects);
        LlmComplexity complexity = LlmComplexity.resolve(settings.llmComplexity(),
                input.correctionComplexity(), version.getDifficulty());
        int maximum = usesConfiguredExperienceMaximum(version)
                ? experienceMaximum(attempt, version, settings, parameters)
                : rules.difficultyMaximum(parameters, attempt.getCategory(), version.getDifficulty(), complexity,
                        attempt.getNodeDifficulty());
        BigDecimal aiScore = Boolean.FALSE.equals(settings.aiAdjustmentEnabled()) ? null : input.aiUsageScore();
        ExperienceAward award = ExperienceEngine.award(new ExperienceInput(
                new ExperienceGrade(input.verdict(), attempt.getCategory(), attempt.isExam(),
                        rubricPercentageForChallengeScore(input.effectiveScore(), settings), Xp.of(maximum)),
                new ExperienceAdjustment(aiScore, parameters.aiBonusPenaltyPercent(), effects, shares),
                null, frozenPenalties == null ? RetryPenaltyPolicy.disabled()
                        : frozenPenalties.policy(attempt, parameters),
                frozenPenalties == null ? PenaltyHistory.none() : frozenPenalties.history(attempt)));
        ExperienceBreakdown breakdown = rules.withCoinBoost(award.breakdown(), effects, awardedCoins, settings,
                input.snapshotCoins(), attempt.getCategory());
        return new Outcome(input.effectiveScore(), input.verdict(), awardedCoins, breakdown.total(), breakdown);
    }

    // Legacy rows can still explain their stored result, but a boost cannot be recalculated without its factor.
    private static List<ReservedItemSnapshot> rewardItems(AttemptEntity attempt) {
        if (attempt.getReservedItemSnapshot() != null) {
            return attempt.getReservedItemSnapshot();
        }
        return ItemEffect.fromCommaSeparated(attempt.getItemEffects()).stream()
                .filter(effect -> attempt.getCategory() != ChallengeCategory.LLM || !effect.isCoinMultiplier())
                .map(effect -> new ReservedItemSnapshot(null, effect.name(), null))
                .toList();
    }

    /** Recalculates score, verdict, and rewards without writing or calling providers.
     * @param attempt original attempt facts
     * @param version pinned academic version
     * @param settings pinned challenge settings
     * @param parameters captured reward parameters
     * @param input replacement grade and the facts the reward rule needs
     * @return reconstructed Motor outcome
     */
    public Outcome calculate(AttemptEntity attempt, ChallengeVersionEntity version,
                             ChallengeSettings settings, AttemptRewardParametersSnapshot parameters,
                             RevisionInput input) {
        BigDecimal source = Objects.requireNonNull(input.sourceQuality(), "sourceQuality");
        Grade grade = grade(attempt, version, settings, challengeScoreFromRubricPercentage(source, settings),
                input.minimumsWaived(), input.requiredMinimumsMetOverride());
        return rewards(attempt, version, settings, parameters, new RewardInput(grade.effectiveScore(),
                grade.verdict(), input.aiUsageScore(), input.snapshotCoins(), attempt.getCorrectionComplexity()),
                input.shares());
    }

    /**
     * Applies streak boost percentages and claimed bonuses to the base reward outcome.
     *
     * <p>Modifier order: rows &rarr; AI_ADJUSTMENT &rarr; CAP &rarr; ITEM_XP_BOOST
     * &rarr; RETRY_PENALTY &rarr; LIFE_LOSS_PENALTY &rarr; RECOVERY_PENALTY &rarr; DAILY_STREAK_BOOST &rarr; CHALLENGE_STREAK_BOOST
     * &rarr; DAILY_GOAL &rarr; DAILY_STREAK &rarr; CHALLENGE_STREAK.
     *
     * <p>Each boost is computed as {@code round_half_up(xp * percent / 100)} over the XP after items and the
     * retry penalty,
     * separately calculated on the same base and added together.
     *
     * @param base base outcome computed from academic rules and item effects
     * @param streaks snapshot counters and awarded streak claims
     * @return updated outcome including streak boosts and bonuses
     */
    public Outcome applyStreaks(Outcome base, StreakRewards streaks) {
        if (base == null) {
            return null;
        }
        BigDecimal baseCoins = base.coins() == null ? BigDecimal.ZERO : base.coins();
        if (streaks == null) {
            ExperienceBreakdown existing = base.experienceBreakdown();
            ExperienceBreakdown updated = existing != null
                    ? new ExperienceBreakdown(base.experience(), baseCoins, existing.rows(), existing.modifiers())
                    : null;
            return new Outcome(base.effectiveScore(), base.verdict(), baseCoins, base.experience(), updated);
        }
        ExperienceBreakdown existing = base.experienceBreakdown() == null
                ? ExperienceBreakdown.none() : base.experienceBreakdown();
        ExperienceAward award = ExperienceStreaks.apply(
                new ExperienceAward(Xp.of(base.experience()), existing), streaks);
        BigDecimal totalCoins = baseCoins.add(BigDecimal.valueOf(streaks.totalBonusCoins()));
        ExperienceBreakdown finalBreakdown = new ExperienceBreakdown(award.experience().points(), totalCoins,
                award.breakdown().rows(), award.breakdown().modifiers());
        return new Outcome(base.effectiveScore(), base.verdict(), totalCoins, award.experience().points(),
                finalBreakdown);
    }
}

