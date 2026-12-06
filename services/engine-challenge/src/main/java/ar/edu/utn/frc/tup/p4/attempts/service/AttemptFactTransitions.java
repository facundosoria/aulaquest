package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptCriterionScoreEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.attempts.model.CriterionScore;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptCriterionScoreRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureCause;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ar.edu.utn.frc.tup.p4.outbox.AttemptClosureOutbox;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies incoming submission and correction facts with durable event receipts.
 *
 * <p>Architectural responsibility: manages attempt lifecycle state transitions upon
 * asynchronous finalization (ATTEMPT_FINALIZED) and correction (CHALLENGE_CORRECTED) events.
 * Resolves race conditions idempotently between timeout-triggered auto-submissions and
 * deferred reception of external corrections from Topic 04 and Topic 05.
 *
 * <p>Linked User Story: G09-HU40 (Attempt Closure Resilience and Consistency).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
@Service
@RequiredArgsConstructor
public class AttemptFactTransitions {
    /** Late incoming facts are acknowledged without reopening a closed attempt. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptFactTransitions.class);
    /** Completed grade status in the correction contract. */
    private static final String COMPLETED = "COMPLETED";
    /** Compilation failure closes with a locally assigned zero score. */
    static final String NO_COMPILE = "NO_COMPILE";
    /** Maximum score accepted from either correction service. */
    private static final BigDecimal MAX_SCORE = BigDecimal.valueOf(100);
    /** Only one correction without a correlating run ID can be safely deferred. */
    private static final int MAX_PENDING_CORRECTIONS = 1;
    /** Academic score column scale. */
    private static final int MAX_SCORE_SCALE = 2;

    /** Submission event vocabulary. */
    public static final String FINALIZED = "ATTEMPT_FINALIZED";
    /** Correction event vocabulary. */
    public static final String CORRECTED = "CHALLENGE_CORRECTED";

    /** Attempt lifecycle persistence. */
    private final AttemptRepository attempts;
    /** Pinned version lookup for deadline comparison. */
    private final ChallengeVersionRepository versions;
    /** Producer-owned challenge type lookup. */
    private final ChallengeRepository challenges;
    /** Durable event identity and deferred-correction records. */
    private final PracticalAttemptEventReceiptRepository receipts;
    /** Whole-second resolution time calculation. */
    private final AttemptResolutionDuration resolutionDuration;
    /** New atomic result and closure use case. */
    private final AttemptCompletionService completion;
    /** Outbox closure and scheduled expiration management. */
    private final AttemptClosureOutbox closures;
    /** Practical rubric breakdown reported with the correction. */
    private final AttemptCriterionScoreRepository criterionScores;

    /** Synchronous course progress projection update. */
    private ProgressProjectionService progress;
    /** Clock used for terminal timestamps. */
    private Clock clock = Clock.systemDefaultZone();
    /** Revisions queued before the first grade; absent in slices without rectifications. */
    private AttemptGradeRectification rectifications;

    /** Injects the optional rectification use case.
     * @param gradeRectifications theoretical grade rectifications
     */
    @Autowired(required = false)
    public void setRectifications(AttemptGradeRectification gradeRectifications) {
        this.rectifications = gradeRectifications;
    }

    /** Injects the optional progress projection update service.
     * @param progressProjection progress update service
     */
    @Autowired(required = false)
    public void setProgress(ProgressProjectionService progressProjection) {
        this.progress = progressProjection;
    }

    /** Injects the application clock used for closure timestamps.
     * @param timeSource application clock
     */
    @Autowired(required = false)
    public void setClock(Clock timeSource) {
        this.clock = Objects.requireNonNullElseGet(timeSource, Clock::systemDefaultZone);
    }

    /**
     * Applies the authoritative submission instant and processes deferred corrections.
     * If the attempt was already auto-submitted to SUBMITTED by the timeout sweep,
     * acknowledges the corrector confirmation, updates timestamps and effective duration,
     * and persists the receipt without failing or restarting the lifecycle.
     *
     * @param eventId platform event or deterministic recovery identity
     * @param attemptId Motor attempt identity
     * @param submittedAt authoritative submission instant
     * @param type challenge type owned by the producer
     */
    @Transactional
    public void applyFinalization(UUID eventId, UUID attemptId, Instant submittedAt, ChallengeType type) {
        AttemptEntity attempt = loadAttempt(attemptId, type);
        if (alreadyRecorded(eventId, attemptId, FINALIZED, null, null)) {
            return;
        }
        LocalDateTime submitted = LocalDateTime.ofInstant(submittedAt, ZoneId.systemDefault());
        if (submitted.equals(attempt.getSubmittedAt())
                && !Boolean.TRUE.equals(attempt.getFinalizationPending())) {
            receipts.save(new PracticalAttemptEventReceiptEntity(eventId, attemptId, FINALIZED, true, null, null));
            processPendingCorrections(attempt, attemptId);
            return;
        }
        if (attempt.getStatus() == AttemptStatus.FAILED) {
            LOGGER.info("LATE_SUBMISSION_FOR_CLOSED_ATTEMPT attemptId={} eventId={} closureReason={}",
                    attemptId, eventId, attempt.getClosureReason());
            receipts.save(new PracticalAttemptEventReceiptEntity(eventId, attemptId, FINALIZED, true, null, null));
            return;
        }
        if (attempt.getStatus() == AttemptStatus.SUBMITTED) {
            processAutoSubmittedFinalization(eventId, attemptId, attempt, submitted);
            return;
        }
        if (attempt.getStatus() != AttemptStatus.STARTED) {
            throw new IllegalStateException("Attempt is not open for submission");
        }
        // The student meets both limits: the personal timer and the closing that caps the attempt
        // (the exception's frozen closing when present, otherwise the version end date).
        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId()).orElse(null);
        LocalDateTime effectiveEnd = AttemptExpirationPolicy.effectiveEnd(attempt.getExpiresAt(), attempt, version);
        boolean late = AttemptExpirationPolicy.isLate(submitted, effectiveEnd);
        attempt.setIsLate(late);
        ChallengeSettings settings = version == null ? null : AcademicVersions.definition(version).settings();
        if (isLateRejected(submitted, effectiveEnd, settings)) {
            rejectLateDelivery(eventId, attempt, submitted, effectiveEnd);
            return;
        }
        attempt.setResolutionDurationSeconds(resolutionDuration.calculate(attempt.getStartedAt(), submitted));
        attempt.setFinalizationPending(false);
        attempt.setSubmittedAt(submitted);
        attempt.setStatus(AttemptStatus.SUBMITTED);
        attempt.setUpdatedAt(LocalDateTime.now(clock));
        attempts.saveAndFlush(attempt);
        closures.recordStatusChange(attempt, type);
        int cancelled = closures.cancelScheduledExpiration(attemptId);
        if (cancelled == 0 && late) {
            LOGGER.warn("EXPIRATION_ALARM_ALREADY_CLAIMED attemptId={} "
                    + "the timeout event left PENDING and must be ignored by its consumer", attemptId);
        }
        receipts.save(new PracticalAttemptEventReceiptEntity(eventId, attemptId, FINALIZED, true, null, null));
        processPendingCorrections(attempt, attemptId);
    }

    /**
     * Processes out-of-order asynchronous corrections that remained pending.
     *
     * @param attempt attempt entity in SUBMITTED status
     * @param attemptId unique identifier of the attempt
     */
    private void processPendingCorrections(AttemptEntity attempt, UUID attemptId) {
        if (attempt.getStatus() != AttemptStatus.SUBMITTED) {
            return;
        }
        List<PracticalAttemptEventReceiptEntity> pending = receipts.findByAttemptIdAndProcessed(attemptId, false);
        if (pending.size() > MAX_PENDING_CORRECTIONS) {
            throw new IllegalStateException("Multiple uncorrelated corrections require reconciliation");
        }
        if (!pending.isEmpty()) {
            PracticalAttemptEventReceiptEntity correction = pending.getFirst();
            if (AttemptCompletionService.CALLBACK_CORRECTED.equals(correction.getEventType())) {
                completion.process(attemptId, new ResultadoCorreccionRequest(
                        correction.getQuality(), attempt.getCorrectionAiUsageScore(),
                        attempt.getCorrectionIdempotencyKey(), null, null, null, null,
                        attempt.getCorrectionComplexity()));
            } else {
                applyCorrection(attempt, correction.getCorrectionStatus(), correction.getQuality(),
                        correction.getCorrectionId(), correction.getRequiredMinimumsMet());
            }
            correction.setProcessed(true);
            applyPendingRectifications(attemptId);
        }
    }

    // Revisions received before the first grade wait for it; an attempt without any returns at once.
    private void applyPendingRectifications(UUID attemptId) {
        if (rectifications != null) {
            rectifications.applyPending(attemptId);
        }
    }

    private void processAutoSubmittedFinalization(
            UUID eventId, UUID attemptId, AttemptEntity attempt, LocalDateTime submitted) {
        if (shouldConfirmTimeoutSubmission(attempt, submitted)
                && !confirmAutoSubmittedTiming(attemptId, eventId, attempt, submitted)) {
            return;
        }
        receipts.save(new PracticalAttemptEventReceiptEntity(eventId, attemptId, FINALIZED, true, null, null));
        processPendingCorrections(attempt, attemptId);
    }

    /** Whether an authoritative fact must confirm a provisional timeout submission.
     * @param attempt attempt receiving the fact
     * @param submitted authoritative submission instant
     * @return true when the stored timing is provisional or the fact moves it earlier
     */
    private static boolean shouldConfirmTimeoutSubmission(AttemptEntity attempt, LocalDateTime submitted) {
        return submitted != null && attempt.getSubmittedAt() != null
                && (Boolean.TRUE.equals(attempt.getFinalizationPending())
                || submitted.isBefore(attempt.getSubmittedAt()));
    }

    /** Applies the authoritative instant, preserving the synthetic cutoff when it is later.
     * @param attemptId attempt identity
     * @param eventId finalization event identity
     * @param attempt attempt receiving the fact
     * @param submitted authoritative submission instant
     * @return whether timing was confirmed rather than rejected
     */
    private boolean confirmAutoSubmittedTiming(
            UUID attemptId, UUID eventId, AttemptEntity attempt, LocalDateTime submitted) {
        LOGGER.info("FINALIZATION_FOR_AUTO_SUBMITTED_ATTEMPT attemptId={} eventId={} "
                + "priorSubmittedAt={} authoritativeSubmittedAt={}",
                attemptId, eventId, attempt.getSubmittedAt(), submitted);
        // A later notification cannot extend the work frozen by an automatic submission.
        LocalDateTime confirmed = submitted.isBefore(attempt.getSubmittedAt())
                ? submitted : attempt.getSubmittedAt();
        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId()).orElse(null);
        LocalDateTime effectiveEnd = AttemptExpirationPolicy.effectiveEnd(attempt.getExpiresAt(), attempt, version);
        ChallengeSettings settings = version == null ? null : AcademicVersions.definition(version).settings();
        if (isLateRejected(confirmed, effectiveEnd, settings)) {
            rejectLateDelivery(eventId, attempt, confirmed, effectiveEnd);
            return false;
        }
        if (attempt.getStartedAt() != null) {
            attempt.setResolutionDurationSeconds(
                    resolutionDuration.calculate(attempt.getStartedAt(), confirmed));
        }
        boolean late = submitted.isAfter(confirmed)
                ? Boolean.TRUE.equals(attempt.getIsLate())
                : AttemptExpirationPolicy.isLate(confirmed, effectiveEnd);
        attempt.setFinalizationPending(false);
        attempt.setSubmittedAt(confirmed);
        attempt.setIsLate(late);
        attempt.setUpdatedAt(LocalDateTime.now(clock));
        attempts.saveAndFlush(attempt);
        return true;
    }

    /** Determines if late submission policy rejects the delivery.
     * @param submitted submission timestamp
     * @param deadline effective deadline limit
     * @param settings challenge academic settings
     * @return true if delivery must be rejected
     */
    private boolean isLateRejected(LocalDateTime submitted, LocalDateTime deadline, ChallengeSettings settings) {
        return settings != null && LateDeliveryPolicy.decide(submitted, deadline,
                settings.latePolicy(), settings.latePenaltyPercent())
                == LateDeliveryPolicy.Outcome.REJECT;
    }

    /** Closes an attempt whose delivery is rejected past deadline.
     * @param eventId platform event identity
     * @param attempt open attempt entity
     * @param submitted submission timestamp
     * @param deadline effective deadline limit
     */
    private void rejectLateDelivery(UUID eventId, AttemptEntity attempt,
            LocalDateTime submitted, LocalDateTime deadline) {
        UUID attemptId = attempt.getId();
        LOGGER.warn("LATE_DELIVERY_REJECTED attemptId={} eventId={} submittedAt={} deadline={}",
                attemptId, eventId, submitted, deadline);
        attempt.setResolutionDurationSeconds(resolutionDuration.calculate(attempt.getStartedAt(), submitted));
        attempt.setSubmittedAt(submitted);
        attempt.setStatus(AttemptStatus.FAILED);
        attempt.setFinalizationPending(false);
        attempt.setClosureReason(ClosureReason.EXPIRED.name());
        LocalDateTime now = LocalDateTime.now(clock);
        attempt.setCompletedAt(now);
        attempt.setUpdatedAt(now);
        attempts.saveAndFlush(attempt);
        closures.cancelScheduledExpiration(attemptId);
        closures.saveAbortedClosure(
                attempt, ClosureReason.EXPIRED.name(), ClosureCause.LATE_DELIVERY_REJECTED);
        if (progress != null) {
            progress.updateOnAttemptClosed(
                    attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getStudentId());
        }
        receipts.save(new PracticalAttemptEventReceiptEntity(eventId, attemptId, FINALIZED, true, null, null));
        for (PracticalAttemptEventReceiptEntity pendingCorrection
                : receipts.findByAttemptIdAndProcessed(attemptId, false)) {
            pendingCorrection.setProcessed(true);
        }
    }

    /**
     * Applies or defers an external correction received using the original event identity.
     *
     * <p>State handling and idempotency:
     * <ul>
     *   <li>If a receipt with the same {@code eventId} was already recorded, discards duplicate processing.</li>
     *   <li>If a previous correction was already processed with the same status and grade, acknowledges idempotently.</li>
     *   <li>If the attempt is in STARTED or PROVISIONING status (awaiting submission), defers the correction
     *       recording a pending receipt to be applied immediately upon submission completion.</li>
     *   <li>If the attempt is closed in FAILED status (due to timeout or timer expiration),
     *       preserves the partial score returned by the corrector (Topic 04 for theoretical) recording
     *       a terminal academic result without reopening the attempt or modifying its closure state.</li>
     *   <li>If the attempt is in SUBMITTED status, applies the correction and transitions the attempt.</li>
     *   <li>The practical rubric breakdown is stored once, in this transaction, only when the
     *       correction is accepted or deferred; a duplicate or a conflict never stores it.</li>
     * </ul>
     *
     * <p>Linked User Story: G09-HU40 (Attempt Closure Resilience and Consistency).
     *
     * @param eventId unique identifier of the correction event or deterministic recovery receipt
     * @param attemptId unique identifier of the attempt in the Engine
     * @param correction correction facts provided by external evaluator (status and score)
     * @param type challenge type owned by the event producer
     * @throws AttemptNotFoundException if the attempt does not exist in the database
     * @throws IllegalArgumentException if the correction does not match expected format or attempt type
     * @throws IllegalStateException if inconsistent reuse of the event identifier is detected
     */
    @Transactional
    public void correctAttempt(UUID eventId, UUID attemptId, CorrectionFact correction, ChallengeType type) {
        String status = correction.status();
        BigDecimal quality = correction.quality();
        String correctionId = correction.correctionId();
        validateCorrection(status, quality);
        if (correction.requiredMinimumsMet() != null
                && (type != ChallengeType.PRACTICAL || !COMPLETED.equals(status))) {
            throw new IllegalArgumentException("Required minimums only apply to completed practical corrections");
        }
        AttemptEntity attempt = loadAttempt(attemptId, type);
        validateMinimumsMode(attempt, correction.requiredMinimumsMet());
        if (alreadyRecorded(eventId, attemptId, CORRECTED, status, quality, correction.requiredMinimumsMet())) {
            return;
        }
        if (hasProcessedDuplicate(attemptId, status, quality, correction.requiredMinimumsMet())) {
            receipts.save(new PracticalAttemptEventReceiptEntity(
                    eventId, attemptId, CORRECTED, true, status, quality, correctionId, correction.requiredMinimumsMet()));
            return;
        }
        if (defersWhileAwaitingFinalization(attempt, status)) {
            requireNoPendingCorrection(attemptId);
            persistCriteria(attemptId, status, correction.criteria());
            receipts.save(new PracticalAttemptEventReceiptEntity(
                    eventId, attemptId, CORRECTED, false, status, quality, correctionId, correction.requiredMinimumsMet()));
            return;
        }
        if (attempt.getStatus() == AttemptStatus.FAILED) {
            if (applyLateCorrection(attempt, attemptId, eventId, quality, correctionId,
                    correction.requiredMinimumsMet())) {
                alignCriteriaWithAcceptedGrade(attemptId, status, quality, correction.criteria());
            }
        } else {
            applyCorrection(attempt, status, quality, correctionId, correction.requiredMinimumsMet());
            persistCriteria(attemptId, status, correction.criteria());
        }
        receipts.save(new PracticalAttemptEventReceiptEntity(
                eventId, attemptId, CORRECTED, true, status, quality, correctionId, correction.requiredMinimumsMet()));
        applyPendingRectifications(attemptId);
    }

    /**
     * Keeps the stored breakdown only while it describes the grade that was accepted.
     *
     * <p>A correction deferred before an unusable finalization can leave its breakdown stored with
     * no result. If a later correction records the result of an already closed attempt, the old
     * breakdown no longer describes that grade: it is cleared, and the accepted fact stores its
     * own breakdown when it carries one. A stored breakdown that matches the accepted grade stays.
     *
     * @param attemptId attempt that just recorded its result
     * @param status accepted correction status
     * @param acceptedQuality grade the accepted result carries
     * @param criteria breakdown of the accepted fact, empty when it carried none
     */
    private void alignCriteriaWithAcceptedGrade(UUID attemptId, String status, BigDecimal acceptedQuality,
            List<CriterionScore> criteria) {
        List<AttemptCriterionScoreEntity> stored = criterionScores.findByAttemptIdOrderByCriterionId(attemptId);
        if (!stored.isEmpty() && !describes(stored, acceptedQuality)) {
            criterionScores.deleteAll(stored);
        }
        persistCriteria(attemptId, status, criteria);
    }

    /** Whether the stored breakdown reproduces the accepted grade.
     * @param stored stored criteria of the attempt
     * @param acceptedQuality grade the accepted result carries
     * @return true when the stored weighted note matches the accepted grade
     */
    private static boolean describes(List<AttemptCriterionScoreEntity> stored, BigDecimal acceptedQuality) {
        List<CriterionScore> criteria = stored.stream()
                .map(AttemptFactTransitions::criterionOf)
                .toList();
        return CriterionScore.weightedScore(criteria).compareTo(acceptedQuality) == 0;
    }

    /** Rebuilds one criterion from its stored row.
     * @param row stored criterion
     * @return criterion with the published detail it carried
     */
    private static CriterionScore criterionOf(AttemptCriterionScoreEntity row) {
        return new CriterionScore(row.getCriterionId(), row.getLabel(), row.getWeight(), row.getScore(),
                row.getDescription(), row.getSource(), row.getEffectiveWeight(),
                Boolean.TRUE.equals(row.getNotApplicable()), row.getMinimum(), row.getMinimumMet(), row.getFeedback(),
                row.getScoringGuidance(), row.getFeedbackLanguage());
    }

    /**
     * Stores the practical rubric breakdown exactly once, after the fact was accepted or deferred.
     *
     * <p>The breakdown is written in the same transaction as the fact it describes, so it survives
     * until that correction is applied. First write wins: a replay, a duplicate grade reported
     * under another identity, or a later rectification never replaces it. A deferred breakdown
     * remains hidden until a visible result exists.
     *
     * @param attemptId attempt whose correction reported the breakdown
     * @param status correction status
     * @param criteria parsed breakdown, empty when the event carried none
     */
    private void persistCriteria(UUID attemptId, String status, List<CriterionScore> criteria) {
        if (criteria.isEmpty() || !COMPLETED.equals(status) || criterionScores.existsByAttemptId(attemptId)) {
            return;
        }
        LocalDateTime createdAt = LocalDateTime.now(clock);
        criterionScores.saveAll(criteria.stream()
                .map(criterion -> AttemptCriterionScoreEntity.builder()
                        .id(UUID.randomUUID())
                        .attemptId(attemptId)
                        .criterionId(criterion.criterionId())
                        .label(criterion.label())
                        .weight(criterion.weight())
                        .score(criterion.score())
                        .contribution(criterion.contribution())
                        .description(criterion.description())
                        .source(criterion.source())
                        .effectiveWeight(criterion.effectiveWeight())
                        .notApplicable(criterion.notApplicable())
                        .minimum(criterion.minimum())
                        .minimumMet(criterion.minimumMet())
                        .feedback(criterion.feedback())
                        .scoringGuidance(criterion.scoringGuidance())
                        .feedbackLanguage(criterion.feedbackLanguage())
                        .createdAt(createdAt)
                        .build())
                .toList());
    }

    /** Whether an equivalent correction was already applied and recorded.
     * @param attemptId attempt identity
     * @param status correction status
     * @param quality correction score
     * @param minimums original optional constraint
     * @return true when a processed receipt already carries the same result
     */
    private boolean hasProcessedDuplicate(UUID attemptId, String status, BigDecimal quality, Boolean minimums) {
        boolean duplicate = false;
        for (var receipt : receipts.findByAttemptIdAndProcessed(attemptId, true)) {
            if (!isCorrectionReceipt(receipt) || !Objects.equals(status, receipt.getCorrectionStatus())) {
                continue;
            }
            if (COMPLETED.equals(status) && !Objects.equals(minimums, receipt.getRequiredMinimumsMet())) {
                throw new IllegalStateException("Original correction minimum constraint cannot be replaced");
            }
            duplicate |= sameScore(quality, receipt.getQuality())
                    && Objects.equals(minimums, receipt.getRequiredMinimumsMet());
        }
        return duplicate;
    }

    /** Whether a receipt belongs to the correction vocabulary this engine stores.
     * @param receipt stored receipt
     * @return true for a Kafka fact or a signed callback
     */
    private static boolean isCorrectionReceipt(PracticalAttemptEventReceiptEntity receipt) {
        return CORRECTED.equals(receipt.getEventType())
                || AttemptCompletionService.CALLBACK_CORRECTED.equals(receipt.getEventType());
    }

    /** Whether the fact must wait for the attempt's provisional submission.
     * @param attempt attempt receiving the correction
     * @param status correction status
     * @return true when the correction is stored as a pending receipt
     */
    private static boolean defersWhileAwaitingFinalization(AttemptEntity attempt, String status) {
        return attempt.getStatus() == AttemptStatus.STARTED || attempt.getStatus() == AttemptStatus.PROVISIONING
                || (Boolean.TRUE.equals(attempt.getFinalizationPending())
                && (COMPLETED.equals(status) || NO_COMPILE.equals(status)));
    }

    /** Refuses a second correction while one still waits to be applied.
     * @param attemptId attempt identity
     */
    private void requireNoPendingCorrection(UUID attemptId) {
        if (!receipts.findByAttemptIdAndProcessed(attemptId, false).isEmpty()) {
            throw new IllegalStateException("A correction without a run ID cannot supersede a pending correction");
        }
    }

    /** Records the score of a correction that arrived after the attempt closed.
     * @param attempt closed attempt
     * @param attemptId attempt identity
     * @param eventId correction event identity
     * @param quality correction score, when the corrector produced one
     * @param correctionId remote correction reference, or null
     * @param minimums original optional practical constraint
     * @return true when the closed attempt kept the correction as its partial result
     */
    private boolean applyLateCorrection(AttemptEntity attempt, UUID attemptId, UUID eventId,
            BigDecimal quality, String correctionId, Boolean minimums) {
        LOGGER.warn("LATE_CORRECTION_FOR_CLOSED_ATTEMPT attemptId={} eventId={} closureReason={}",
                attemptId, eventId, attempt.getClosureReason());
        if (!ClosureReason.EXPIRED.name().equals(attempt.getClosureReason())) {
            return false;
        }
        if (minimums != null && attempt.getRequiredMinimumsMet() == null) {
            attempt.setRequiredMinimumsMet(minimums);
            attempts.saveAndFlush(attempt);
        }
        boolean recorded = quality != null && completion.recordPartialResultForClosedAttempt(attemptId, quality);
        if (recorded) {
            recordCorrectionId(attempt, correctionId);
        }
        return recorded;
    }

    /**
     * Keeps the correction that produced the attempt result (#316). It is written once, in the
     * transaction that records the result, and never replaced: a duplicated, deferred, recovered or
     * later correction leaves the first reference in place. A correction without one stores nothing.
     *
     * <p>The authoritative row is read again instead of saving the caller's reference. Applying a
     * deferred correction clears the persistence context after the finalization flush, so the outer
     * instance can be detached and its version stale. The reload also decides first-write-wins from
     * the stored state.
     *
     * @param attempt attempt that has just received its result
     * @param correctionId remote correction reference, or null
     */
    private void recordCorrectionId(AttemptEntity attempt, String correctionId) {
        if (correctionId == null) {
            return;
        }
        AttemptEntity current = attempts.findByIdForUpdate(attempt.getId())
                .orElseThrow(() -> new AttemptNotFoundException(attempt.getId()));
        if (current.getCorrectionId() == null) {
            current.setCorrectionId(correctionId);
            attempts.save(current);
        }
    }

    private AttemptEntity loadAttempt(UUID attemptId, ChallengeType type) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (!challenges.existsByIdAndType(attempt.getChallengeId(), type)) {
            throw new IllegalArgumentException("Attempt does not belong to the event producer's challenge type");
        }
        return attempt;
    }

    private boolean alreadyRecorded(UUID eventId, UUID attemptId, String eventType, String status, BigDecimal quality) {
        return alreadyRecorded(eventId, attemptId, eventType, status, quality, null);
    }

    private boolean alreadyRecorded(UUID eventId, UUID attemptId, String eventType, String status,
            BigDecimal quality, Boolean minimums) {
        return receipts.findById(eventId).map(receipt -> {
            if (!attemptId.equals(receipt.getAttemptId()) || !eventType.equals(receipt.getEventType())
                    || !Objects.equals(status, receipt.getCorrectionStatus())
                    || !sameScore(quality, receipt.getQuality())) {
                throw new IllegalStateException("Practical event ID reused with different content");
            }
            if (!Objects.equals(minimums, receipt.getRequiredMinimumsMet())) {
                enrichPendingConstraint(receipt, minimums);
            }
            return true;
        }).orElse(false);
    }

    /** A correction announced before the producer published the constraint may gain it once,
     * while it is still pending. Nothing ever removes or rewrites an applied or explicit value.
     * @param receipt already stored receipt
     * @param minimums incoming optional constraint
     */
    private void enrichPendingConstraint(PracticalAttemptEventReceiptEntity receipt, Boolean minimums) {
        if (receipt.isProcessed() || receipt.getRequiredMinimumsMet() != null || minimums == null) {
            throw new IllegalStateException("Practical event ID reused with a different minimum constraint");
        }
        receipt.setRequiredMinimumsMet(minimums);
        receipts.save(receipt);
        LOGGER.info("PENDING_CORRECTION_CONSTRAINT_ENRICHED eventId={} attemptId={}",
                receipt.getEventId(), receipt.getAttemptId());
    }

    private boolean sameScore(BigDecimal first, BigDecimal second) {
        return first == null ? second == null : second != null && first.compareTo(second) == 0;
    }

    private void validateCorrection(String status, BigDecimal quality) {
        if (COMPLETED.equals(status)) {
            if (quality == null || quality.compareTo(BigDecimal.ZERO) < 0
                    || quality.compareTo(MAX_SCORE) > 0
                    || quality.stripTrailingZeros().scale() > MAX_SCORE_SCALE) {
                throw new IllegalArgumentException("Completed practical correction needs a valid score");
            }
        } else if (status == null || status.isBlank() || quality != null) {
            throw new IllegalArgumentException("An ungraded practical correction needs a reason and no score");
        }
    }

    private void applyCorrection(AttemptEntity attempt, String status, BigDecimal quality,
            String correctionId, Boolean minimums) {
        if (attempt.getStatus() != AttemptStatus.SUBMITTED) {
            throw new IllegalStateException("Attempt is not awaiting its first practical correction");
        }
        if (NO_COMPILE.equals(status)) {
            if (!completion.completeCompilationFailure(attempt.getId(), attempt.getCorrectionIdempotencyKey())) {
                throw new IllegalStateException("Practical attempt already has an academic result");
            }
            recordCorrectionId(attempt, correctionId);
            return;
        }
        if (COMPLETED.equals(status)) {
            if (minimums != null) {
                validateMinimumsMode(attempt, minimums);
                AttemptEntity current = attempts.findByIdForUpdate(attempt.getId())
                        .orElseThrow(() -> new AttemptNotFoundException(attempt.getId()));
                current.setRequiredMinimumsMet(minimums);
                attempts.saveAndFlush(current);
            }
            if (!completion.process(attempt.getId(), new ResultadoCorreccionRequest(
                    quality, null, attempt.getCorrectionIdempotencyKey(), null))) {
                throw new IllegalStateException("Practical attempt already has an academic result");
            }
            recordCorrectionId(attempt, correctionId);
            return;
        }
        // A correction that needs a professor still carries the technical feedback the student sees.
        attempt.setPracticalCorrectionReason(status);
        attempt.setUpdatedAt(LocalDateTime.now(clock));
        attempts.save(attempt);
        recordCorrectionId(attempt, correctionId);
    }

    /** Keeps unsupported constraints out of both applied and deferred manual flows.
     * @param attempt original correction owner
     * @param minimums optional original constraint
     */
    private void validateMinimumsMode(AttemptEntity attempt, Boolean minimums) {
        if (minimums == null) {
            return;
        }
        var version = versions.findById(attempt.getChallengeVersionId())
                .orElseThrow(() -> new IllegalStateException("The original academic version is unavailable"));
        GradingMode mode = AcademicVersions.definition(version).settings().gradingMode();
        if (mode == GradingMode.MANUAL || mode == GradingMode.MIXED) {
            throw new IllegalArgumentException("Required minimums only apply to automatic practical grading");
        }
    }
}
