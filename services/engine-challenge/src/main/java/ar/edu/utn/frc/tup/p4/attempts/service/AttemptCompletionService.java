package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptResultConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Applies corrector callbacks and commits terminal outcomes atomically.
 * Result, rewards, projection, and closure event share one transaction.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptCompletionService {
    /** Receipt vocabulary for signed HTTP callbacks awaiting finalization. */
    public static final String CALLBACK_CORRECTED = "CORRECTED";

    /** Incident and applied-result logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptCompletionService.class);

    /** Locked attempt state and lifecycle writes. */
    private final AttemptRepository attempts;
    /** Academic result persistence and idempotency lookups. */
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
    /** Effective AI input derived from stored Tema 07 facts. */
    private final AttemptRewardFinalizer aiFinalizer;
    /** Pending and processed practical receipts for out-of-order corrections. */
    private final PracticalAttemptEventReceiptRepository receipts;
    /** Frozen explanation of the awarded experience. */
    private final AttemptExperienceBreakdownStore experienceBreakdowns;
    /** Clock used to record evaluation timestamps. */
    private final Clock clock;
    /** Streak and daily goal evaluator and reward processor. */
    private final StreakService streakService;
    /** Configuration properties gating deferred AI evaluation wait rules. */
    private final AttemptAiWaitProperties aiWaitProperties;
    /** Frozen reward eligibility shared by every closure path. */
    private final AttemptRewardEligibility rewardEligibility;

    /**
     * Evaluates whether correction reception should be deferred when the attempt
     * has not yet been submitted (status STARTED or PROVISIONING).
     * If the attempt is waiting for submission, registers a durable event receipt
     * with pending status (processed = false) to be processed upon submission arrival.
     *
     * @param attemptId unique identifier of the attempt
     * @param request correction payload received via HTTP callback
     * @return true if correction was deferred, or false if it should follow normal processing
     */
    @Transactional
    public boolean deferIfAwaitingFinalization(UUID attemptId, ResultadoCorreccionRequest request) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> {
                    LOGGER.warn("CALLBACK_UNKNOWN_ATTEMPT intentoId={}", attemptId);
                    return new AttemptNotFoundException(attemptId);
                });

        if (!Objects.equals(attempt.getCorrectionIdempotencyKey(), request.idempotencyKey())) {
            LOGGER.warn("CALLBACK_INVALID_KEY intentoId={}", attemptId);
            throw new AttemptResultConflictException(
                    "Correction idempotency key does not match attempt " + attemptId);
        }

        Optional<AttemptResultEntity> stored = results.findFirstByAttemptId(attemptId);
        if (stored.isPresent()) {
            if (Objects.equals(stored.get().getIdempotencyKey(), request.idempotencyKey())) {
                LOGGER.info("CALLBACK_DUPLICATE intentoId={} idempotencyKey={}",
                        attemptId, request.idempotencyKey());
                return false;
            }
            LOGGER.warn("CALLBACK_CLOSED_ATTEMPT intentoId={} idempotencyKey={}",
                    attemptId, request.idempotencyKey());
            throw new AttemptResultConflictException(
                    "Attempt " + attemptId + " already has a registered result");
        }

        if (attempt.getStatus() == AttemptStatus.STARTED || attempt.getStatus() == AttemptStatus.PROVISIONING
                || (attempt.getStatus() == AttemptStatus.SUBMITTED
                && Boolean.TRUE.equals(attempt.getFinalizationPending()))) {
            return deferPracticalReceipt(attempt, attemptId, request);
        }

        return false;
    }

    /** Processes the signed correction result.
     * @param attemptId corrected attempt
     * @param request callback result
     * @return {@code true} when applied, or {@code false} for an idempotent duplicate
     */
    @Transactional
    public boolean process(UUID attemptId, ResultadoCorreccionRequest request) {
        return process(attemptId, request, false);
    }

    /** Closes a compilation failure with a zero grade, including manual grading modes.
     * @param attemptId corrected attempt
     * @param idempotencyKey correction identity captured when opening the attempt
     * @return true when applied, or false for an idempotent duplicate
     */
    @Transactional
    public boolean completeCompilationFailure(UUID attemptId, String idempotencyKey) {
        return process(attemptId, new ResultadoCorreccionRequest(
                BigDecimal.ZERO, null, idempotencyKey, null), true);
    }

    /**
     * Records an academic result with the partial score obtained for an attempt that is already closed
     * due to expiration (ClosureReason.EXPIRED).
     *
     * <p>Translates the corrector grade onto the pinned challenge scale and persists the partial
     * {@link AttemptResultEntity} with FAILED status so as not to alter the terminal closure of the attempt,
     * and updates the progress projection to reflect the actual score achieved.
     *
     * <p>First-write-wins: If a result already exists for this attempt, subsequent partial grades
     * are treated as duplicates and ignored.
     *
     * <p>Linked User Story: G09-HU40 (Attempt Closure Resilience and Consistency).
     *
     * @param attemptId unique identifier of the closed attempt
     * @param score partial score received
     * @return true if the result was recorded, false if already exists or score is null
     * @throws AttemptNotFoundException if the attempt does not exist
     */
    @Transactional
    public boolean recordPartialResultForClosedAttempt(UUID attemptId, BigDecimal score) {
        if (score == null) {
            return false;
        }
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> {
                    LOGGER.warn("RECORD_PARTIAL_UNKNOWN_ATTEMPT attemptId={}", attemptId);
                    return new AttemptNotFoundException(attemptId);
                });

        if (attempt.getStatus() != AttemptStatus.FAILED
                || !ClosureReason.EXPIRED.name().equals(attempt.getClosureReason())) {
            LOGGER.info("RECORD_PARTIAL_SKIPPED_NOT_EXPIRED attemptId={} status={} reason={}",
                    attemptId, attempt.getStatus(), attempt.getClosureReason());
            return false;
        }

        Optional<AttemptResultEntity> existing = results.findFirstByAttemptId(attemptId);
        if (existing.isPresent()) {
            LOGGER.info("RECORD_PARTIAL_RESULT_ALREADY_EXISTS attemptId={}", attemptId);
            return false;
        }

        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId()).orElse(null);
        ChallengeSettings settings = version == null ? null : AcademicVersions.definition(version).settings();
        BigDecimal normalized = outcomeCalculator.challengeScoreFromRubricPercentage(score, settings);
        BigDecimal rounded = outcomeCalculator.roundedPartialScore(normalized, settings);

        LocalDateTime now = LocalDateTime.now(clock);
        String idempotencyKey = attempt.getCorrectionIdempotencyKey() != null
                ? attempt.getCorrectionIdempotencyKey() : UUID.randomUUID().toString();
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .status(AcademicResultStatus.FAILED)
                .score(rounded)
                .idempotencyKey(idempotencyKey)
                .evaluatedAt(now)
                .createdBy(attempt.getStudentId())
                .createdAt(now)
                .build();
        results.saveAndFlush(result);

        ChallengeType challengeType = attempt.getChallengeId() == null
                ? null
                : challenges.findById(attempt.getChallengeId()).map(ChallengeEntity::getType).orElse(null);
        closures.recordStatusChange(attempt, challengeType);

        progress.updateOnAttemptClosed(
                attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getStudentId());
        LOGGER.info("PARTIAL_RESULT_PRESERVED_FOR_CLOSED_ATTEMPT attemptId={} score={} rounded={}",
                attemptId, score, rounded);
        return true;
    }

    private boolean process(UUID attemptId, ResultadoCorreccionRequest request, boolean compilationFailure) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> {
                    LOGGER.warn("CALLBACK_UNKNOWN_ATTEMPT intentoId={}", attemptId);
                    return new AttemptNotFoundException(attemptId);
                });

        if (!Objects.equals(attempt.getCorrectionIdempotencyKey(), request.idempotencyKey())) {
            LOGGER.warn("CALLBACK_INVALID_KEY intentoId={}", attemptId);
            throw new AttemptResultConflictException(
                    "Correction idempotency key does not match attempt " + attemptId);
        }
        // One result per attempt and a unique key per attempt: the stored
        // result tells a repeated callback apart from a closed attempt.
        Optional<AttemptResultEntity> stored = results.findFirstByAttemptId(attemptId);
        if (AttemptCallbackPolicy.isDuplicateCallback(stored, request.idempotencyKey())) {
            LOGGER.info("CALLBACK_DUPLICATE intentoId={} idempotencyKey={}",
                    attemptId, request.idempotencyKey());
            return false;
        }
        if (stored.isPresent()) {
            LOGGER.warn("CALLBACK_CLOSED_ATTEMPT intentoId={} idempotencyKey={}",
                    attemptId, request.idempotencyKey());
            throw new AttemptResultConflictException(
                    "Attempt " + attemptId + " already has a registered result");
        }
        if (AttemptCallbackPolicy.awaitsFinalization(attempt)) {
            return deferPracticalReceipt(attempt, attemptId, request);
        }
        if (attempt.getStatus() != AttemptStatus.SUBMITTED) {
            LOGGER.warn("CALLBACK_INVALID_STATUS intentoId={} status={}", attemptId, attempt.getStatus());
            throw new AttemptResultConflictException(
                    "Attempt " + attemptId + " is not awaiting correction: " + attempt.getStatus());
        }

        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId())
                .orElseThrow(() -> {
                    LOGGER.warn("CALLBACK_UNKNOWN_VERSION intentoId={} versionId={}",
                            attemptId, attempt.getChallengeVersionId());
                    return new ChallengeVersionUnavailableException();
                });
        ChallengeEntity challenge = challenges.findById(attempt.getChallengeId())
                .orElseThrow(() -> {
                    LOGGER.warn("CALLBACK_UNKNOWN_CHALLENGE intentoId={} challengeId={}",
                            attemptId, attempt.getChallengeId());
                    return new ChallengeNotFoundException(attempt.getChallengeId());
                });
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        GradingMode gradingMode = settings.gradingMode();

        LocalDateTime evaluatedAt = LocalDateTime.now(clock);
        BigDecimal sourceScore = compilationFailure ? null
                : outcomeCalculator.challengeScoreFromRubricPercentage(request.score(), settings);
        AttemptOutcomeCalculator.Grade grade = outcomeCalculator.grade(attempt, version, settings, sourceScore);
        BigDecimal rounded = grade.effectiveScore();
        AcademicResultStatus verdict = IdeTutorialClosing.verdict(challenge, grade.verdict());
        if (grade.latePenaltyApplied()) {
            LOGGER.info("CALLBACK_LATE_PENALTY intentoId={} percent={} score={} penalized={}",
                    attemptId, settings.latePenaltyPercent(), request.score(), grade.correctedScore());
        }
        AttemptResultEntity result = AttemptResultEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(attemptId)
                .status(verdict)
                .score(rounded)
                .idempotencyKey(request.idempotencyKey())
                .evaluatedAt(evaluatedAt)
                .createdBy(attempt.getStudentId())
                .createdAt(evaluatedAt)
                .build();
        results.saveAndFlush(result);

        if (IdeTutorialClosing.needsManualGrading(compilationFailure, challenge, gradingMode)) {
            attempt.setStatus(AttemptStatus.PENDING_MANUAL);
            attempt.setCorrectionComplexity(request.complexity());
            attempt.setCorrectionAiUsageScore(request.aiUsageScore());
            attempt.setUpdatedAt(evaluatedAt);
            attempts.save(attempt);
            closures.recordStatusChange(attempt, challenge.getType());
            LOGGER.info("CALLBACK_PENDING_MANUAL intentoId={} gradingMode={}", attemptId, gradingMode);
            return true;
        }

        boolean aiEnabled = settings.aiAdjustmentEnabled() == null || settings.aiAdjustmentEnabled();
        AttemptRewardFinalizer.AiInput aiInput = aiFinalizer.resolveAiInput(attemptId, request.aiUsageScore());
        BigDecimal effectiveAi = aiInput.score();
        boolean tutorWaitEnabled = aiWaitProperties != null && aiWaitProperties.isTutorWaitEnabled();
        if (IdeTutorialClosing.waitsForAi(challenge, aiInput, Boolean.TRUE.equals(attempt.getTutorEnabled()),
                tutorWaitEnabled)
                && deferWhileAiPending(
                        attempt, challenge, verdict, aiEnabled, request, compilationFailure, evaluatedAt)) {
            return true;
        }

        IdeTutorialClosing.suppressRewards(challenge, attempt);
        rewardEligibility.suppressRepeatRewards(attempt);
        AttemptRewardParametersSnapshot parameters = snapshots.decode(attempt.getRewardParametersSnapshot());
        int snapshotCoins = parameters.coinsFor(Boolean.TRUE.equals(attempt.getIsMandatory()));
        AttemptOutcomeCalculator.Outcome baseOutcome = outcomeCalculator.rewards(attempt, version, settings,
                parameters, new AttemptOutcomeCalculator.RewardInput(rounded, verdict, effectiveAi,
                        snapshotCoins, request.complexity()),
                experienceBreakdowns.sharesOf(attemptId));
        attempt.setStatus(AttemptStatus.COMPLETED);
        attempt.setCompletedAt(evaluatedAt);
        attempt.setUpdatedAt(evaluatedAt);
        StreakRewards streakRewards = streakService.evaluateAndClaim(attempt, verdict);
        AttemptOutcomeCalculator.Outcome outcome = outcomeCalculator.applyStreaks(baseOutcome, streakRewards);
        if (compilationFailure) {
            attempt.setPracticalCorrectionReason("NO_COMPILE");
        }
        attempt.setCoins(outcome.coins());
        attempt.setExperience(outcome.experience());
        attempt.setCorrectionComplexity(request.complexity());
        attempt.setCorrectionAiUsageScore(effectiveAi);
        attempts.save(attempt);
        experienceBreakdowns.replace(attemptId, outcome.experienceBreakdown());

        progress.updateOnAttemptClosed(
                attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getStudentId());

        closures.saveCompletedClosure(attempt, version, challenge, result);
        LOGGER.info("CALLBACK_CORRECTION_PROCESSED intentoId={} verdict={} score={}",
                attemptId, verdict, rounded);
        return true;
    }

    private boolean deferWhileAiPending(AttemptEntity attempt, ChallengeEntity challenge,
            AcademicResultStatus verdict, boolean aiEnabled, ResultadoCorreccionRequest request,
            boolean compilationFailure, LocalDateTime evaluatedAt) {
        if (compilationFailure
                || challenge.getType() != ChallengeType.PRACTICAL
                || verdict != AcademicResultStatus.PASSED
                || !aiEnabled
                || attempt.getCategory() == ChallengeCategory.RECOVERY) {
            return false;
        }
        attempt.setAiEvaluationPending(true);
        attempt.setCorrectionComplexity(request.complexity());
        attempt.setUpdatedAt(evaluatedAt);
        attempts.save(attempt);
        closures.recordStatusChange(attempt, challenge.getType());
        LOGGER.info("CALLBACK_AWAITING_AI intentoId={} verdict={}", attempt.getId(), verdict);
        return true;
    }

    private boolean deferPracticalReceipt(
            AttemptEntity attempt, UUID attemptId, ResultadoCorreccionRequest request) {
        ChallengeEntity challenge = challenges.findById(attempt.getChallengeId()).orElse(null);
        if (challenge == null || (challenge.getType() != ChallengeType.PRACTICAL
                && !Boolean.TRUE.equals(attempt.getFinalizationPending()))) {
            return false;
        }
        LOGGER.info("CALLBACK_DEFERRED_AWAITING_FINALIZATION intentoId={} status={} idempotencyKey={}",
                attemptId, attempt.getStatus(), request.idempotencyKey());
        List<PracticalAttemptEventReceiptEntity> pending = receipts.findByAttemptIdAndProcessed(attemptId, false);
        if (!pending.isEmpty()) {
            PracticalAttemptEventReceiptEntity existing = pending.getFirst();
            if (existing.getQuality() != null && request.score() != null
                    && existing.getQuality().compareTo(request.score()) == 0) {
                LOGGER.info("CALLBACK_DEFERRED_DUPLICATE intentoId={} idempotencyKey={}",
                        attemptId, request.idempotencyKey());
                return true;
            }
            throw new AttemptResultConflictException(
                    "A correction without a run ID cannot supersede a pending correction");
        }
        receipts.save(new PracticalAttemptEventReceiptEntity(
                UUID.randomUUID(), attemptId, CALLBACK_CORRECTED, false, "COMPLETED", request.score()));
        attempt.setCorrectionComplexity(request.complexity());
        attempt.setCorrectionAiUsageScore(request.aiUsageScore());
        attempts.save(attempt);
        return true;
    }
}
