package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import lombok.RequiredArgsConstructor;

/**
 * Reads the academic frame of a pinned attempt version: the scale of its score, the threshold
 * that approved it and the top of its experience.
 *
 * <p>The student cannot read the challenge definition, so the result carries these values to
 * explain why the attempt passed or failed and what its experience is measured against.
 */
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptAcademicFrameQuery {

    /** Owner of the reward rules behind the experience maximum. */
    private final AttemptOutcomeCalculator calculator;
    /** Reader of the reward parameters frozen when the attempt opened. */
    private final RewardSnapshotReader snapshots;

    /**
     * Values that frame the academic result of one attempt.
     *
     * @param maxExperience top of the experience scale, or null when no frozen parameters can resolve it
     * @param approvalThreshold approval threshold of the pinned version
     * @param maxScore top of the score scale of the pinned version
     * @param thresholdInclusive whether a score equal to the threshold approves
     */
    public record Frame(Integer maxExperience, int approvalThreshold, int maxScore, boolean thresholdInclusive) {
    }

    /**
     * Resolves the frame of the version an attempt pinned.
     *
     * @param attempt attempt whose result is being read
     * @param version pinned academic version
     * @return scale, threshold and experience maximum of the attempt
     */
    public Frame of(AttemptEntity attempt, ChallengeVersionEntity version) {
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        return new Frame(maxExperience(attempt, version, settings),
                AttemptGradingPolicy.resolvedThreshold(version.getApprovalThreshold()),
                calculator.scoreScale(settings),
                Boolean.TRUE.equals(settings.thresholdInclusive()));
    }

    /**
     * Resolves the top of the experience scale.
     *
     * <p>A configured experience needs no frozen parameters. The historical fallback does, so a
     * row stored before the snapshot existed reports no maximum instead of failing the read.
     *
     * @param attempt attempt being read
     * @param version pinned academic version
     * @param settings pinned settings
     * @return the experience maximum, or null when the frozen parameters are unavailable
     */
    private Integer maxExperience(AttemptEntity attempt, ChallengeVersionEntity version, ChallengeSettings settings) {
        if (calculator.usesConfiguredExperienceMaximum(version) && settings.xp() != null) {
            return settings.xp();
        }
        try {
            return calculator.experienceMaximum(attempt, version, settings,
                    snapshots.decode(attempt.getRewardParametersSnapshot()));
        } catch (IllegalStateException missingSnapshot) {
            return null;
        }
    }
}
