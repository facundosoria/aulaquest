package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

/** Read-only preview of a theoretical grade revision. */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptReevaluationPreviewService {
    /** Maximum theoretical quality. */
    private static final BigDecimal MAX_QUALITY = BigDecimal.valueOf(100);
    /** Known attempts. */
    private final AttemptRepository attempts;
    /** Current academic results. */
    private final AttemptResultRepository results;
    /** Pinned academic version. */
    private final ChallengeVersionRepository versions;
    /** Producer-owned challenge type. */
    private final ChallengeRepository challenges;
    /** Original reward parameters. */
    private final RewardSnapshotReader snapshots;
    /** Pure outcome reconstruction. */
    private final AttemptOutcomeCalculator calculator;
    /** Pure read of course progress under a proposed result. */
    private final ProgressProjectionService progress;
    /** Legacy daily-streak claims, read only to reproduce the stored result. */
    private final LegacyDailyStreakClaims legacyDailyStreaks;
    /** Dual-streak snapshot and claims of the attempt. */
    private final StreakService streaks;
    /** Read-only eligibility for a previously failed attempt's first award. */
    private final AttemptRewardEligibility rewardEligibility;

    /** Before/after values for an academic revision. This method has no write path.
     * @param attemptId existing attempt
     * @param previousSourceQuality former raw quality
     * @param sourceQuality replacement raw quality
     * @param previousScore former effective score
     * @param proposedScore replacement effective score
     * @param previousVerdict former verdict
     * @param proposedVerdict replacement verdict
     * @param previousCoins former coin award
     * @param proposedCoins replacement coin award
     * @param coinDifference proposed minus former coins
     * @param previousExperience former experience award
     * @param proposedExperience replacement experience award
     * @param experienceDifference proposed minus former experience
     * @param previousProgress former challenge progress
     * @param proposedProgress replacement challenge progress
     */
    public record Preview(UUID attemptId, BigDecimal previousSourceQuality, BigDecimal sourceQuality,
                          BigDecimal previousScore, BigDecimal proposedScore,
                          AcademicResultStatus previousVerdict, AcademicResultStatus proposedVerdict,
                          BigDecimal previousCoins, BigDecimal proposedCoins, BigDecimal coinDifference,
                          int previousExperience, int proposedExperience, int experienceDifference,
                          ChallengeProgressStatus previousProgress,
                          ChallengeProgressStatus proposedProgress) {
    }

    /**
     * Previews a source-owned theoretical revision without accepting the source event.
     * The caller supplies the source's previous and replacement raw qualities.
     *
     * <p>For a version that does not use proportional experience and whose score scale is not 100,
     * attempts closed before automatic scores were mapped to that scale keep the corrector's
     * percentage. Their stored baseline is reproduced with that historical encoding, so previewing
     * the same quality can report a repair delta in score, verdict, coins, or experience.
     * @param attemptId completed theoretical attempt
     * @param previousQuality previous raw quality from the source
     * @param quality replacement raw quality from the source
     * @return read-only comparison of current and replacement results
     */
    @Transactional(readOnly = true)
    public Preview previewTheoretical(UUID attemptId, BigDecimal previousQuality, BigDecimal quality) {
        requireQuality(previousQuality);
        requireQuality(quality);
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (attempt.getStatus() != AttemptStatus.COMPLETED || attempt.getDeletedAt() != null
                || !challenges.existsByIdAndType(attempt.getChallengeId(), ChallengeType.THEORETICAL)) {
            throw new AttemptResultConflictException("Attempt is not a completed theoretical attempt: " + attemptId);
        }
        AttemptResultEntity stored = results.findByAttemptId(attemptId)
                .orElseThrow(() -> new AttemptResultConflictException("Attempt has no academic result: " + attemptId));
        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId())
                .orElseThrow(ChallengeVersionUnavailableException::new);
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        AttemptRewardParametersSnapshot parameters = snapshots.decode(attempt.getRewardParametersSnapshot());
        int snapshotCoins = parameters.coinsFor(Boolean.TRUE.equals(attempt.getIsMandatory()));
        // Stored rewards include the streak bonuses and boosts frozen at closure. The legacy
        // daily-streak claim (V64) is read only to reproduce results closed before dual streaks.
        StreakRewards storedStreaks = legacyDailyStreaks.mergeInto(attemptId,
                streaks.storedRewardsOf(attemptId).orElse(StreakRewards.none()));
        AttemptOutcomeCalculator.Outcome previousBase = calculator.calculate(attempt, version, settings,
                parameters, new AttemptOutcomeCalculator.RevisionInput(previousQuality, null, snapshotCoins,
                        List.of(), false));
        AttemptOutcomeCalculator.Outcome previous = calculator.applyStreaks(
                previousBase.withStoredBoundaryFailure(attempt, version, stored), storedStreaks);
        if (!matches(attempt, stored, previous) && mayStoreLegacyPercentage(version, settings)) {
            // Rows closed before the automatic score was mapped to the challenge scale kept the
            // corrector's percentage. Reproduce that encoding so the baseline stays verifiable
            // without a migration or a recalculation.
            previousBase = legacyOutcome(attempt, version, settings, parameters, previousQuality, snapshotCoins);
            previous = calculator.applyStreaks(
                    previousBase.withStoredBoundaryFailure(attempt, version, stored), storedStreaks);
        }
        requireMatchingBaseline(attempt, stored, previous);
        AttemptOutcomeCalculator.Outcome proposedBase = calculator.calculate(attempt, version, settings,
                parameters, new AttemptOutcomeCalculator.RevisionInput(quality, null, snapshotCoins, List.of(), false));
        boolean suppressRewards = stored.getStatus() != AcademicResultStatus.PASSED
                && rewardEligibility.alreadyApproved(attempt);
        AttemptOutcomeCalculator.Outcome proposed = suppressRewards ? proposedBase.withoutRewards()
                : calculator.applyStreaks(proposedBase, streaks.simulate(attempt, proposedBase.verdict()));
        ProgressProjectionService.ProgressPreview projected = progress.previewResultChange(
                attempt.getOrganizationId(), attempt.getStudentId(), attempt.getChallengeId(),
                attempt.getCourseId(), attemptId, proposed.effectiveScore(),
                proposed.verdict());
        return new Preview(attemptId, previousQuality, quality, stored.getScore(), proposed.effectiveScore(),
                stored.getStatus(), proposed.verdict(), attempt.getCoins(), proposed.coins(),
                proposed.coins().subtract(attempt.getCoins()), attempt.getExperience(), proposed.experience(),
                proposed.experience() - attempt.getExperience(), projected.previousStatus(),
                projected.proposedStatus());
    }

    private static void requireQuality(BigDecimal quality) {
        if (quality == null || quality.signum() < 0 || quality.compareTo(MAX_QUALITY) > 0
                || quality.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Theoretical source quality must be between 0 and 100 with two decimals");
        }
    }

    private static boolean matches(AttemptEntity attempt, AttemptResultEntity stored,
                                   AttemptOutcomeCalculator.Outcome previous) {
        return stored.getScore() != null && attempt.getCoins() != null && attempt.getExperience() != null
                && stored.getScore().compareTo(previous.effectiveScore()) == 0
                && stored.getStatus() == previous.verdict()
                && attempt.getCoins().compareTo(previous.coins()) == 0
                && attempt.getExperience() == previous.experience();
    }

    private static void requireMatchingBaseline(AttemptEntity attempt, AttemptResultEntity stored,
                                                AttemptOutcomeCalculator.Outcome previous) {
        if (!matches(attempt, stored, previous)) {
            throw new AttemptResultConflictException(
                    "Historical grading inputs do not reproduce the current result of attempt " + attempt.getId());
        }
    }

    private boolean mayStoreLegacyPercentage(ChallengeVersionEntity version, ChallengeSettings settings) {
        return !calculator.usesConfiguredExperienceMaximum(version)
                && settings.maxScore() != ChallengeSettings.DEFAULT_MAX_SCORE;
    }

    private AttemptOutcomeCalculator.Outcome legacyOutcome(AttemptEntity attempt, ChallengeVersionEntity version,
            ChallengeSettings settings, AttemptRewardParametersSnapshot parameters, BigDecimal previousQuality,
            int snapshotCoins) {
        AttemptOutcomeCalculator.Grade legacy = calculator.grade(attempt, version, settings, previousQuality);
        return calculator.rewards(attempt, version, settings, parameters,
                new AttemptOutcomeCalculator.RewardInput(legacy.effectiveScore(), legacy.verdict(), null,
                        snapshotCoins, attempt.getCorrectionComplexity()));
    }
}
