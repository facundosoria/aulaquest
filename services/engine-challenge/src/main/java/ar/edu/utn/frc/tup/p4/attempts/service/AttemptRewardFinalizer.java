package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptAiEvaluationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptAiEvaluationRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Single owner of deferred reward finalization for attempts awaiting their AI evaluation.
 *
 * <p>Reads the effective AI input derived from the stored Tema 07 facts (any terminal row, with or
 * without score, wins over pending ones) and runs the same reward pipeline the immediate correction
 * path uses: frozen PAR snapshot, category, items, LLM complexity and the PAR-05 adjustment. One
 * attempt closes once: the pending flag clears in the same transaction as the rewards and the closure
 * event, so a repeated trigger finds nothing to do.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptRewardFinalizer {

    /** Finalization outcome logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptRewardFinalizer.class);

    /** Locked attempt state and lifecycle writes. */
    private final AttemptRepository attempts;
    /** Stored academic result lookup. */
    private final AttemptResultRepository results;
    /** Pinned academic version lookup. */
    private final ChallengeVersionRepository versions;
    /** Challenge metadata lookup for the closure payload. */
    private final ChallengeRepository challenges;
    /** Transactional closure event persistence. */
    private final AttemptClosureOutbox closures;
    /** Synchronous course progress projection update. */
    private final ProgressProjectionService progress;
    /** Shared academic and reward calculations. */
    private final AttemptOutcomeCalculator outcomeCalculator;
    /** Decoder for rewards captured when the attempt opened. */
    private final RewardSnapshotReader snapshots;
    /** Durable AI evaluation facts. */
    private final AttemptAiEvaluationRepository aiEvaluations;
    /** Frozen explanation of the awarded experience. */
    private final AttemptExperienceBreakdownStore experienceBreakdowns;
    /** Streak and daily goal evaluator and reward processor. */
    private final StreakService streakService;
    /** Frozen reward eligibility shared by every closure path. */
    private final AttemptRewardEligibility rewardEligibility;
    /** Revisions queued while the AI evaluation was pending; absent in slices without rectifications. */
    private AttemptGradeRectification rectifications;

    /** Injects the optional rectification use case.
     * @param gradeRectifications grade rectifications
     */
    @Autowired(required = false)
    public void setRectifications(AttemptGradeRectification gradeRectifications) {
        rectifications = gradeRectifications;
    }

    /** Classification of the stored Tema 07 facts resolved for one attempt. */
    public enum AiInputState {
        /** A calculated terminal fact: its score prevails over the correction callback. */
        TERMINAL_SCORE,
        /** A terminal fact without score: a neutral input prevails over the correction callback. */
        TERMINAL_NEUTRAL,
        /** Only deferred announcements exist: the callback score applies, or the wait stays open. */
        PENDING,
        /** No fact was announced: the callback score applies immediately, even when absent. */
        UNANNOUNCED
    }

    /**
     * Effective AI input for one attempt's reward calculation.
     *
     * @param state classification of the stored facts that produced this input
     * @param score AI usage score to apply, null when the resolution is neutral
     */
    public record AiInput(AiInputState state, BigDecimal score) {

        /**
         * Whether a stored terminal fact already closes the AI wait.
         *
         * @return true for a terminal score or a terminal neutral state
         */
        public boolean isTerminal() {
            return state == AiInputState.TERMINAL_SCORE || state == AiInputState.TERMINAL_NEUTRAL;
        }
    }

    /**
     * Resolves how the stored Tema 07 facts and the correction callback combine into the AI input.
     *
     * <p>One ordered read classifies the attempt: a stored terminal fact (with score, or neutral
     * without one) prevails over the callback {@code score_uso_ia}; a deferred announcement leaves
     * the callback score in charge and only keeps the wait open when the callback carries none;
     * with no announcement the callback closes the correction immediately, neutrally when absent.
     *
     * @param attemptId attempt identifier
     * @param callbackScore score_uso_ia carried by the correction callback, nullable
     * @return resolved AI input, never null
     */
    @Transactional(readOnly = true)
    public AiInput resolveAiInput(UUID attemptId, BigDecimal callbackScore) {
        List<AttemptAiEvaluationEntity> facts = aiEvaluations.findByAttemptIdOrderByReceivedAtAsc(attemptId);
        Optional<AttemptAiEvaluationEntity> terminal = facts.stream()
                .filter(fact -> AiEvaluationStates.isTerminal(fact.getSourceEventType()))
                .findFirst();
        if (terminal.isPresent()) {
            BigDecimal score = terminalScore(terminal.get());
            return new AiInput(score == null ? AiInputState.TERMINAL_NEUTRAL : AiInputState.TERMINAL_SCORE, score);
        }
        AiInputState state = facts.isEmpty() ? AiInputState.UNANNOUNCED : AiInputState.PENDING;
        return new AiInput(state, callbackScore);
    }

    private static BigDecimal terminalScore(AttemptAiEvaluationEntity fact) {
        if (!AiEvaluationStates.SCORE_CALCULATED.equals(fact.getSourceEventType()) || fact.getScore() == null) {
            return null;
        }
        return BigDecimal.valueOf(fact.getScore());
    }

    /**
     * Closes a pending attempt whose terminal AI state arrived.
     *
     * @param attemptId attempt awaiting its AI evaluation
     * @return true when this call computed rewards and closed the attempt
     */
    @Transactional
    public boolean finalizePendingAttempt(UUID attemptId) {
        return finalizePendingAttempt(attemptId, false);
    }

    /**
     * Closes a pending attempt, neutralizing the AI input on timeout.
     *
     * @param attemptId attempt awaiting its AI evaluation past its deadline
     * @param allowNeutral true to close with a neutral AI adjustment when no terminal
     *        state arrived; false to keep waiting
     * @return true when this call computed rewards and closed the attempt
     */
    @Transactional
    public boolean finalizePendingAttempt(UUID attemptId, boolean allowNeutral) {
        return finalizeLockedAttempt(attemptId, null, allowNeutral, false);
    }

    /**
     * Closes an overdue attempt whose AI wait outlived its correction deadline.
     *
     * <p>The sweep selection happens outside the attempt lock, so this entry point revalidates the
     * locked attempt against the same cutoff: it must still be pending its AI evaluation, still be
     * SUBMITTED, and have been submitted strictly before the cutoff. An attempt refreshed or
     * submitted at or after the cutoff stays untouched for the next sweep.
     *
     * @param attemptId attempt awaiting its AI evaluation past its deadline
     * @param cutoff exclusive upper bound of the sweep selection
     * @return true when this call computed rewards and closed the attempt
     */
    @Transactional
    public boolean finalizeOverdueAttempt(UUID attemptId, LocalDateTime cutoff) {
        return finalizeLockedAttempt(attemptId, cutoff, true, false);
    }

    /** Expires only an unannounced AI wait, rechecking its facts under the attempt lock.
     * @param attemptId waiting attempt
     * @param cutoff exclusive submission deadline
     * @return whether this call closed the wait
     */
    @Transactional
    public boolean finalizeSilentWait(UUID attemptId, LocalDateTime cutoff) {
        return finalizeLockedAttempt(attemptId, cutoff, true, true);
    }

    private boolean finalizeLockedAttempt(UUID attemptId, LocalDateTime cutoff, boolean allowNeutral,
            boolean silentOnly) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId).orElse(null);
        if (attempt == null) {
            LOGGER.warn("AI_FINALIZE_UNKNOWN_ATTEMPT intentoId={}", attemptId);
            return false;
        }
        if (!Boolean.TRUE.equals(attempt.getAiEvaluationPending())
                || Boolean.TRUE.equals(attempt.getFinalizationPending())) {
            return false;
        }
        if (attempt.getStatus() == AttemptStatus.COMPLETED
                || attempt.getStatus() == AttemptStatus.FAILED) {
            attempt.setAiEvaluationPending(false);
            attempts.save(attempt);
            return false;
        }
        if (attempt.getStatus() != AttemptStatus.SUBMITTED) {
            return false;
        }
        if (cutoff != null
                && (attempt.getSubmittedAt() == null || !attempt.getSubmittedAt().isBefore(cutoff))) {
            LOGGER.warn("AI_FINALIZE_ATTEMPT_REFRESHED intentoId={} submittedAt={} cutoff={}",
                    attemptId, attempt.getSubmittedAt(), cutoff);
            return false;
        }
        Optional<AttemptResultEntity> stored = results.findFirstByAttemptId(attemptId);
        if (stored.isEmpty()) {
            attempt.setAiEvaluationPending(false);
            attempts.save(attempt);
            return false;
        }
        AttemptResultEntity result = stored.get();
        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId())
                .orElseThrow(() -> {
                    LOGGER.warn("AI_FINALIZE_UNKNOWN_VERSION intentoId={} versionId={}",
                            attemptId, attempt.getChallengeVersionId());
                    return new ChallengeVersionUnavailableException();
                });
        ChallengeEntity challenge = challenges.findById(attempt.getChallengeId())
                .orElseThrow(() -> {
                    LOGGER.warn("AI_FINALIZE_UNKNOWN_CHALLENGE intentoId={} challengeId={}",
                            attemptId, attempt.getChallengeId());
                    return new ChallengeNotFoundException(attempt.getChallengeId());
                });
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        AiInput aiInput = resolveAiInput(attemptId, attempt.getCorrectionAiUsageScore());
        if (silentOnly && aiInput.state() != AiInputState.UNANNOUNCED) {
            return false;
        }
        if (!allowNeutral && !aiInput.isTerminal()) {
            return false;
        }
        BigDecimal aiScore = aiInput.score();
        AcademicResultStatus verdict = result.getStatus();
        BigDecimal rounded = result.getScore();

        rewardEligibility.suppressRepeatRewards(attempt);
        AttemptRewardParametersSnapshot parameters = snapshots.decode(attempt.getRewardParametersSnapshot());
        int snapshotCoins = parameters.coinsFor(Boolean.TRUE.equals(attempt.getIsMandatory()));
        AttemptOutcomeCalculator.Outcome baseOutcome = outcomeCalculator.rewards(attempt, version, settings,
                parameters, new AttemptOutcomeCalculator.RewardInput(rounded, verdict, aiScore,
                        snapshotCoins, attempt.getCorrectionComplexity()),
                experienceBreakdowns.sharesOf(attemptId));
        LocalDateTime closedAt = LocalDateTime.now();
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setCompletedAt(closedAt);
        attempt.setUpdatedAt(closedAt);
        attempt.setAiEvaluationPending(false);
        StreakRewards streakRewards = streakService.evaluateAndClaim(attempt, verdict);
        AttemptOutcomeCalculator.Outcome outcome = outcomeCalculator.applyStreaks(baseOutcome, streakRewards);

        attempt.setCoins(outcome.coins());
        attempt.setExperience(outcome.experience());
        attempt.setCorrectionAiUsageScore(aiScore);
        attempts.save(attempt);
        experienceBreakdowns.replace(attemptId, outcome.experienceBreakdown());

        progress.updateOnAttemptClosed(
                attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getStudentId());

        closures.saveCompletedClosure(attempt, version, challenge, result);
        applyPendingRectifications(attemptId);
        LOGGER.info("AI_REWARD_FINALIZED intentoId={} verdict={} aiScore={} neutral={}",
                attemptId, verdict, aiScore, aiScore == null);
        return true;
    }

    // Revisions received while the AI evaluation was pending apply with the first grade.
    private void applyPendingRectifications(UUID attemptId) {
        if (rectifications != null) {
            rectifications.applyPending(attemptId);
        }
    }
}
