package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptRewardFinalizer.AiInput;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.integration.courses.client.CourseAccessClient;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records the professor-assigned grade and finalizes rewards or awaits AI evaluation.
 *
 * <p>Architectural responsibility: orchestrates manual and mixed correction of attempts, validating
 * instructor role and course membership. Applies late delivery deductions (late penalty)
 * evaluating personal timer expiration (expires_at) prior to score rounding,
 * computing the academic verdict and emitting the transactional closure event.
 *
 * <p>Linked User Story: G09-HU40 (Attempt Closure Resilience and Consistency).
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ManualGradingService {
    /** Incident and applied-grade logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ManualGradingService.class);

    /** Locked attempt state and lifecycle writes. */
    private final AttemptRepository attempts;
    /** Academic result persistence. */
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
    /** Professor assignment to the attempt's course. */
    private final CourseAccessClient courseAccess;
    /** Effective AI input derived from stored Tema 07 facts. */
    private final AttemptRewardFinalizer aiFinalizer;
    /** Frozen explanation of the awarded experience. */
    private final AttemptExperienceBreakdownStore experienceBreakdowns;
    /** Streak and daily goal evaluator and reward processor. */
    private final StreakService streakService;
    /** Configuration properties gating deferred AI evaluation wait rules. */
    private final AttemptAiWaitProperties aiWaitProperties;
    /** Frozen reward eligibility shared by every closure path. */
    private final AttemptRewardEligibility rewardEligibility;

    /** Applies a professor-entered grade and closes the attempt.
     * MANUAL grades from SUBMITTED or PENDING_MANUAL, MIXED only from PENDING_MANUAL, AUTOMATIC never.
     * Theoretical challenges are always rejected: Teoricos owns their manual grading and the Motor
     * closes them directly when CHALLENGE_CORRECTED arrives, so grading them here would grade twice.
     * @param challengeId validated against the attempt's challenge
     * @param attemptId attempt to grade
     * @param score professor-assigned score before any configured late-delivery penalty
     * @param professorId grading professor identity
     * @param admin whether the caller is an admin, who is not restricted to assigned courses
     * @param organizationId the grader's organization; another one's attempt looks missing
     */
    @Transactional
    public void grade(UUID challengeId, UUID attemptId, BigDecimal score, UUID professorId, boolean admin,
            UUID organizationId) {
        AttemptEntity attempt = attempts.findByIdAndOrganizationIdForUpdate(attemptId, organizationId)
                .filter(found -> found.belongsTo(organizationId))
                .orElseThrow(() -> {
                    LOGGER.warn("MANUAL_GRADE_UNKNOWN_ATTEMPT intentoId={}", attemptId);
                    return new AttemptNotFoundException(attemptId);
                });
        if (!challengeId.equals(attempt.getChallengeId())) {
            LOGGER.warn("MANUAL_GRADE_CHALLENGE_MISMATCH intentoId={} expected={} got={}",
                    attemptId, attempt.getChallengeId(), challengeId);
            throw new AttemptNotFoundException(attemptId);
        }
        if (challenges.existsByIdAndType(challengeId, ChallengeType.THEORETICAL)) {
            LOGGER.warn("MANUAL_GRADE_THEORETICAL intentoId={}", attemptId);
            throw new AttemptResultConflictException(
                    "Theoretical attempt " + attemptId + " is graded by Teoricos "
                            + "and cannot receive a manual grade in the Motor");
        }
        if (!admin && !courseAccess.isEditorOf(professorId, attempt.getCourseId(), attempt.getOrganizationId())) {
            LOGGER.warn("MANUAL_GRADE_COURSE_DENIED intentoId={} professor={} course={}",
                    attemptId, professorId, attempt.getCourseId());
            throw new CourseAccessDeniedException(
                    "Professor " + professorId + " has no editing assignment in course " + attempt.getCourseId());
        }

        AttemptStatus currentStatus = requireGradeableStatus(attempt);

        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId())
                .orElseThrow(() -> {
                    LOGGER.warn("MANUAL_GRADE_UNKNOWN_VERSION intentoId={} versionId={}",
                            attemptId, attempt.getChallengeVersionId());
                    return new ChallengeVersionUnavailableException();
                });
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        GradingMode gradingMode = settings.gradingMode();
        if (gradingMode == GradingMode.AUTOMATIC) {
            LOGGER.warn("MANUAL_GRADE_WRONG_MODE intentoId={} gradingMode={}", attemptId, gradingMode);
            throw new AttemptResultConflictException(
                    "Attempt " + attemptId + " is configured for automatic grading");
        }
        if (gradingMode == GradingMode.MIXED && (currentStatus != AttemptStatus.PENDING_MANUAL
                || results.findFirstByAttemptId(attemptId).isEmpty())) {
            LOGGER.warn("MANUAL_GRADE_AWAITING_CORRECTOR intentoId={} status={}", attemptId, currentStatus);
            throw new AttemptResultConflictException(
                    "Attempt " + attemptId + " is mixed and must wait for its corrector result before a manual grade");
        }
        if (score.compareTo(BigDecimal.valueOf(settings.maxScore())) > 0) {
            LOGGER.warn("MANUAL_GRADE_ABOVE_MAXIMUM intentoId={} score={} maxScore={}",
                    attemptId, score, settings.maxScore());
            throw ValidationException.business(EngineErrorCode.ENGINE_SCORE_ABOVE_MAXIMUM,
                    "Score exceeds the challenge maximum of " + settings.maxScore(), "score", score,
                    Map.of("max", settings.maxScore()));
        }

        LocalDateTime gradedAt = LocalDateTime.now();
        AttemptOutcomeCalculator.Grade grade = outcomeCalculator.grade(attempt, version, settings, score);
        BigDecimal rounded = grade.effectiveScore();
        AcademicResultStatus verdict = grade.verdict();
        if (grade.latePenaltyApplied()) {
            LOGGER.info("MANUAL_GRADE_LATE_PENALTY intentoId={} rawScore={} penalizedScore={} penaltyPercent={}",
                    attemptId, score, grade.correctedScore(), settings.latePenaltyPercent());
        }

        AttemptResultEntity result = resolveResult(attempt, rounded, verdict, professorId, gradedAt);
        ChallengeEntity challenge = challenges.findById(attempt.getChallengeId())
                .orElseThrow(() -> {
                    LOGGER.warn("MANUAL_GRADE_UNKNOWN_CHALLENGE intentoId={} challengeId={}",
                            attemptId, attempt.getChallengeId());
                    return new ChallengeNotFoundException(attempt.getChallengeId());
                });
        boolean aiEnabled = settings.aiAdjustmentEnabled() == null || settings.aiAdjustmentEnabled();
        AiInput aiInput = aiFinalizer.resolveAiInput(attemptId, attempt.getCorrectionAiUsageScore());
        BigDecimal effectiveAi = aiInput.score();
        attempt.setCorrectionAiUsageScore(effectiveAi);
        if (awaitsAiEvaluation(attempt, verdict, aiEnabled, aiInput)) {
            attempt.setStatus(AttemptStatus.SUBMITTED);
            attempt.setAiEvaluationPending(true);
            attempt.setUpdatedAt(gradedAt);
            attempts.save(attempt);
            closures.recordStatusChange(attempt, challenge.getType());
            LOGGER.info("MANUAL_GRADE_AWAITING_AI intentoId={} verdict={}", attemptId, verdict);
            return;
        }

        rewardEligibility.suppressRepeatRewards(attempt);
        AttemptRewardParametersSnapshot parameters = snapshots.decode(attempt.getRewardParametersSnapshot());
        int snapshotCoins = parameters.coinsFor(Boolean.TRUE.equals(attempt.getIsMandatory()));
        AttemptOutcomeCalculator.Outcome baseOutcome = outcomeCalculator.rewards(attempt, version, settings,
                parameters, new AttemptOutcomeCalculator.RewardInput(rounded, verdict, effectiveAi,
                        snapshotCoins, attempt.getCorrectionComplexity()),
                experienceBreakdowns.sharesOf(attemptId));
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setCompletedAt(gradedAt);
        attempt.setUpdatedAt(gradedAt);
        attempt.setAiEvaluationPending(false);
        StreakRewards streakRewards = streakService.evaluateAndClaim(attempt, verdict);
        AttemptOutcomeCalculator.Outcome outcome = outcomeCalculator.applyStreaks(baseOutcome, streakRewards);

        attempt.setCoins(outcome.coins());
        attempt.setExperience(outcome.experience());
        attempts.save(attempt);
        experienceBreakdowns.replace(attemptId, outcome.experienceBreakdown());

        progress.updateOnAttemptClosed(
                attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getStudentId());

        closures.saveCompletedClosure(attempt, version, challenge, result);
        LOGGER.info("MANUAL_GRADE_APPLIED intentoId={} verdict={} score={} professor={}",
                attemptId, verdict, rounded, professorId);
    }

    private static AttemptStatus requireGradeableStatus(AttemptEntity attempt) {
        UUID attemptId = attempt.getId();
        AttemptStatus currentStatus = attempt.getStatus();
        if (Boolean.TRUE.equals(attempt.getAiEvaluationPending())
                || Boolean.TRUE.equals(attempt.getFinalizationPending())
                || (currentStatus != AttemptStatus.SUBMITTED && currentStatus != AttemptStatus.PENDING_MANUAL)) {
            LOGGER.warn("MANUAL_GRADE_INVALID_STATUS intentoId={} status={}", attemptId, currentStatus);
            throw new AttemptResultConflictException(
                    "Attempt " + attemptId + " cannot receive a manual grade in status: " + currentStatus);
        }
        return currentStatus;
    }

    private boolean awaitsAiEvaluation(
            AttemptEntity attempt, AcademicResultStatus verdict, boolean aiEnabled, AiInput aiInput) {
        boolean tutorWaitEnabled = aiWaitProperties != null && aiWaitProperties.isTutorWaitEnabled();
        return verdict == AcademicResultStatus.PASSED && attempt.getCategory() != ChallengeCategory.RECOVERY
                && aiEnabled && AttemptCallbackPolicy.awaitsAiInput(aiInput,
                        Boolean.TRUE.equals(attempt.getTutorEnabled()), tutorWaitEnabled);
    }

    private AttemptResultEntity resolveResult(
            AttemptEntity attempt, BigDecimal rounded, AcademicResultStatus verdict,
            UUID professorId, LocalDateTime gradedAt) {
        return results.findFirstByAttemptId(attempt.getId())
                .map(existing -> {
                    existing.setScore(rounded);
                    existing.setStatus(verdict);
                    existing.setEvaluatedAt(gradedAt);
                    return results.save(existing);
                })
                .orElseGet(() -> results.saveAndFlush(AttemptResultEntity.builder()
                        .id(UUID.randomUUID())
                        .attemptId(attempt.getId())
                        .status(verdict)
                        .score(rounded)
                        .idempotencyKey(attempt.getId().toString() + "-manual")
                        .evaluatedAt(gradedAt)
                        .createdBy(professorId)
                        .createdAt(gradedAt)
                        .build()));
    }
}
