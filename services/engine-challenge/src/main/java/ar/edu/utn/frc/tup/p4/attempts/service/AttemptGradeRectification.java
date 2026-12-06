package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.RectifiedCriterion;
import ar.edu.utn.frc.tup.p4.attempts.model.ExperienceBreakdown;
import ar.edu.utn.frc.tup.p4.attempts.model.GradeRevisionCalculation;
import ar.edu.utn.frc.tup.p4.attempts.model.StreakRewards;
import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressProjectionService;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ClosureReason;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.model.AttemptRewardParametersSnapshot;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionConflictEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionCriterionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptGradeRevisionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptResultEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionConflictRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptGradeRevisionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptResultRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.ChallengeVersionRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies grade rectifications (contracts G04-Motor v0.5 and G05-Motor v0.3) to completed attempts.
 * The attempt keeps its submission, timestamps, counters and original closure event; only its
 * result, rewards and course progress are recalculated with the inputs pinned when it closed.
 *
 * <p>An attempt that closed as {@code FAILED} because it expired may hold a partial result, recorded when a
 * late correction arrived. That result is a score and nothing else: it awards no coins or experience and its
 * verdict stays {@code FAILED}. A rectification of that attempt moves the score and nothing more, so the grade
 * the source shows and the one the Motor stores stay the same.
 */
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptGradeRectification {
    /** Rectification event vocabulary. */
    public static final String RECTIFIED = "CHALLENGE_GRADE_RECTIFIED";
    /** The revision is the current source of the attempt result. */
    public static final String APPLIED = "APPLIED";
    /** Waiting for the first grade, an earlier revision, or a known source baseline. */
    public static final String PENDING = "PENDING";
    /** Older than or equal to a revision already applied. */
    public static final String SUPERSEDED = "SUPERSEDED";
    /** Cannot be applied without explicit resolution; the attempt is left untouched. */
    public static final String CONFLICT = "CONFLICT";

    /** Revisions reaching each processing state, tagged by status only. */
    public static final String REVISIONS_METRIC = "grade.rectification.revisions";
    /** Revisions whose source quality or minimums flag differed from Motor's calculation. */
    public static final String SOURCE_MISMATCH_METRIC = "grade.rectification.source_mismatch";

    /** Row identifier prefix used for rubric criterion XP shares. */
    private static final String CRITERION_ROW_PREFIX = "criterion-";
    /** Row identifier prefix used for practical dimension XP shares. */
    private static final String DIMENSION_ROW_PREFIX = "dimension-";

    /** Rectification logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AttemptGradeRectification.class);
    /** Maximum source quality, the same scale as CHALLENGE_CORRECTED. */
    private static final BigDecimal MAX_QUALITY = BigDecimal.valueOf(100);
    /** Source quality decimals. */
    private static final int MAX_SCALE = 2;
    /** Revision one is the first correction. */
    private static final int FIRST_RECTIFICATION = 2;
    /** Maximum length of conflict_reason column. */
    private static final int MAX_CONFLICT_REASON_LENGTH = 64;
    /** Prefix for durable conflicts caused by invalid criterion breakdown shapes. */
    private static final String INVALID_CRITERIA_PREFIX = "invalid-criteria: ";
    /** States in which the first grade has not been applied yet. */
    private static final Set<AttemptStatus> AWAITING_FIRST_GRADE =
            EnumSet.of(AttemptStatus.PROVISIONING, AttemptStatus.STARTED, AttemptStatus.SUBMITTED);

    /** Locked attempt state. */
    private final AttemptRepository attempts;
    /** Current academic result. */
    private final AttemptResultRepository results;
    /** Pinned academic version. */
    private final ChallengeVersionRepository versions;
    /** Producer-owned challenge type. */
    private final ChallengeRepository challenges;
    /** First-correction receipts that keep the revision-one source grade. */
    private final PracticalAttemptEventReceiptRepository receipts;
    /** Received revisions and their application state. */
    private final AttemptGradeRevisionRepository revisions;
    /** Reward parameters captured on opening. */
    private final RewardSnapshotReader snapshots;
    /** Shared academic and reward calculation. */
    private final AttemptOutcomeCalculator calculator;
    /** Course progress projection. */
    private final ProgressProjectionService progress;
    /** Contradictory receipts kept as evidence. */
    private final AttemptGradeRevisionConflictRepository conflicts;
    /** Held result snapshot of each applied revision. */
    private final AttemptResultPropagationRecorder propagation;
    /** Frozen explanation of the awarded experience. */
    private final AttemptExperienceBreakdownStore experienceBreakdowns;
    /** Revision state telemetry. */
    private final MeterRegistry meters;
    /** Clock for recorded timestamps. */
    private final Clock clock;
    /** Legacy daily-streak claims, read only to reproduce the stored result. */
    private final LegacyDailyStreakClaims legacyDailyStreaks;
    /** Dual-streak snapshot and claims of the attempt. */
    private final StreakService streaks;
    /** Serialized eligibility for revisions of previously failed attempts. */
    private final AttemptRewardEligibility rewardEligibility;

    /**
     * Records a rectification and applies it, and any queued next revisions, when it is the next
     * revision of a completed attempt and its former grade matches the stored source grade.
     *
     * @param eventId platform event identity
     * @param rawFact validated-on-entry rectification
     * @param authority content owner of the producer, stored as the revision source
     * @return application state of the revision, or {@link #CONFLICT} when an event, revision or
     *         audit identity is reused with other content; the stored revision is kept unchanged
     * @throws IllegalArgumentException when the fact is invalid or the attempt belongs to another authority
     */
    @Transactional
    public String apply(UUID eventId, GradeRectificationFact rawFact, ChallengeType authority) {
        GradeRectificationFact fact = normalizeForAuthority(rawFact, authority);
        validate(fact);
        AttemptEntity attempt = lock(fact.attemptId(), authority);
        String source = authority.name();
        Optional<AttemptGradeRevisionEntity> sameEvent = revisions.findBySourceEventId(eventId);
        if (sameEvent.isPresent()) {
            return sameContent(sameEvent.get(), fact) ? sameEvent.get().getApplicationStatus()
                    : recordConflict(eventId, fact, source, "event-id-reused");
        }
        Optional<AttemptGradeRevisionEntity> sameRevision = revisions.findByAttemptIdAndSourceAndSourceRevision(
                fact.attemptId(), source, fact.gradeRevision());
        if (sameRevision.isPresent()) {
            if (!sameContent(sameRevision.get(), fact)) {
                return recordConflict(eventId, fact, source, "revision-reused");
            }
            LOGGER.info("GRADE_RECTIFICATION_DUPLICATE attemptId={} revision={} eventId={}",
                    fact.attemptId(), fact.gradeRevision(), eventId);
            return sameRevision.get().getApplicationStatus();
        }
        if (revisions.findByAttemptIdAndSourceAndSourceAuditId(fact.attemptId(), source, fact.auditId()).isPresent()) {
            // The audit is unique per attempt in V50; inserting it under another revision would fail forever.
            return recordConflict(eventId, fact, source, "audit-id-reused");
        }
        AttemptGradeRevisionEntity revision = revisions.saveAndFlush(received(eventId, fact, source));
        if (fact.criteriaValidationError() != null) {
            String reason = truncate(INVALID_CRITERIA_PREFIX + fact.criteriaValidationError(),
                    MAX_CONFLICT_REASON_LENGTH);
            LOGGER.warn("GRADE_RECTIFICATION_INVALID_CRITERIA attemptId={} revision={} eventId={} detail={}",
                    fact.attemptId(), fact.gradeRevision(), eventId, fact.criteriaValidationError());
            markConflict(revision, reason);
            return revision.getApplicationStatus();
        }
        decide(attempt, revision);
        return revision.getApplicationStatus();
    }

    private void decide(AttemptEntity attempt, AttemptGradeRevisionEntity revision) {
        UUID attemptId = attempt.getId();
        List<AttemptGradeRevisionEntity> history = revisions.findByAttemptIdOrderBySourceRevisionAsc(attemptId);
        Optional<AttemptGradeRevisionEntity> current = history.stream()
                .filter(row -> APPLIED.equals(row.getApplicationStatus())).reduce((first, second) -> second);
        int currentRevision = current.map(AttemptGradeRevisionEntity::getSourceRevision).orElse(1);
        if (revision.getSourceRevision() <= currentRevision) {
            mark(revision, SUPERSEDED);
            return;
        }
        if (AWAITING_FIRST_GRADE.contains(attempt.getStatus())) {
            LOGGER.info("GRADE_RECTIFICATION_PENDING attemptId={} revision={} reason=awaiting-first-grade",
                    attemptId, revision.getSourceRevision());
            return;
        }
        Optional<AttemptResultEntity> result = results.findByAttemptId(attemptId);
        if (!(attempt.getStatus() == AttemptStatus.COMPLETED || holdsPartialResult(attempt)) || result.isEmpty()) {
            markConflict(revision, "attempt-not-completed");
            return;
        }
        Baseline baseline = firstBaseline(attemptId);
        for (AttemptGradeRevisionEntity applied : history) {
            if (APPLIED.equals(applied.getApplicationStatus())) {
                baseline = baselineAfter(applied, baseline);
            }
        }
        // The history holds the managed received row, so a queued next revision is applied right after it.
        applyChain(attempt, result.get(), history, currentRevision + 1, baseline);
        if (PENDING.equals(revision.getApplicationStatus())) {
            // Gaps and former-grade mismatches wait for the missing revision, which applies the chain.
            LOGGER.info("GRADE_RECTIFICATION_PENDING attemptId={} revision={} reason=awaiting-previous-revision",
                    attemptId, revision.getSourceRevision());
        }
    }

    /**
     * Applies revisions that arrived before the first grade, in the transaction that closed the
     * attempt with it, so they apply as soon as the attempt closes.
     *
     * @param attemptId attempt whose first grade was just applied
     */
    @Transactional
    public void applyPending(UUID attemptId) {
        List<AttemptGradeRevisionEntity> history = revisions.findByAttemptIdOrderBySourceRevisionAsc(attemptId);
        if (history.stream().noneMatch(row -> PENDING.equals(row.getApplicationStatus()))
                || history.stream().anyMatch(row -> APPLIED.equals(row.getApplicationStatus()))) {
            return;
        }
        // Only apply() stores revisions, and it already checked the attempt belongs to their source.
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        Optional<AttemptResultEntity> result = results.findByAttemptId(attemptId);
        if ((attempt.getStatus() == AttemptStatus.COMPLETED || holdsPartialResult(attempt)) && result.isPresent()) {
            applyChain(attempt, result.get(), history, FIRST_RECTIFICATION, firstBaseline(attemptId));
        }
    }

    private AttemptEntity lock(UUID attemptId, ChallengeType authority) {
        AttemptEntity attempt = attempts.findByIdForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (!challenges.existsByIdAndType(attempt.getChallengeId(), authority)) {
            throw new IllegalArgumentException("Grade rectification attempt is not " + authority);
        }
        return attempt;
    }

    private void applyChain(AttemptEntity attempt, AttemptResultEntity result,
            List<AttemptGradeRevisionEntity> history, int firstRevision, Baseline firstBaseline) {
        Baseline baseline = firstBaseline;
        int next = firstRevision;
        Optional<AttemptGradeRevisionEntity> candidate = pendingRevision(history, next);
        while (candidate.isPresent() && baseline.sourceQuality() != null
                && baseline.sourceQuality().compareTo(candidate.get().getPreviousQuality()) == 0
                && applyRevision(attempt, result, candidate.get(), baseline)) {
            baseline = baselineAfter(candidate.get(), baseline);
            next++;
            candidate = pendingRevision(history, next);
        }
    }

    private Baseline firstBaseline(UUID attemptId) {
        BigDecimal first = firstGrade(attemptId);
        return new Baseline(first, first, false, null, experienceBreakdowns.sharesOf(attemptId), false);
    }

    private Baseline baselineAfter(AttemptGradeRevisionEntity revision, Baseline previousBaseline) {
        List<AttemptGradeRevisionCriterionEntity> rows = revision.getCriteria();
        if (rows != null && !rows.isEmpty()) {
            GradeRevisionCalculation.Calculation calculation = GradeRevisionCalculation.calculate(rows);
            Boolean minimumsOverride = calculation.requiredMinimumsMet() != null
                    ? calculation.requiredMinimumsMet()
                    : previousBaseline.requiredMinimumsMet();
            return new Baseline(revision.originalSourceQuality(), revision.getQuality(),
                    revision.isMinimumsWaived(), minimumsOverride,
                    calculation.shares(), calculation.dimensions());
        }
        return new Baseline(revision.originalSourceQuality(), revision.getQuality(),
                revision.isMinimumsWaived(), previousBaseline.requiredMinimumsMet(),
                previousBaseline.shares(), previousBaseline.dimensions());
    }

    private static Optional<AttemptGradeRevisionEntity> pendingRevision(List<AttemptGradeRevisionEntity> history,
            int sourceRevision) {
        return history.stream()
                .filter(row -> row.getSourceRevision() == sourceRevision && PENDING.equals(row.getApplicationStatus()))
                .findFirst();
    }

    private boolean applyRevision(AttemptEntity attempt, AttemptResultEntity result,
            AttemptGradeRevisionEntity revision, Baseline baseline) {
        ChallengeVersionEntity version = versions.findById(attempt.getChallengeVersionId())
                .orElseThrow(ChallengeVersionUnavailableException::new);
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        if (ChallengeType.PRACTICAL.name().equals(revision.getSource())
                && settings.gradingMode() != GradingMode.AUTOMATIC) {
            // Tema 05 only owns the automatic grade; MANUAL and MIXED belong to the professor (G05 contract, P7).
            markConflict(revision, "manual-grade");
            return false;
        }
        AuthoritativeResolution resolution = resolveAuthoritativeCalculation(revision);
        if (holdsPartialResult(attempt)) {
            return applyPartialRevision(attempt, result, revision, baseline.effectiveQuality(), settings, resolution);
        }
        // The base coins come from the snapshot frozen when the attempt opened, like at closure.
        AttemptRewardParametersSnapshot parameters = snapshots.decode(attempt.getRewardParametersSnapshot());
        int snapshotCoins = parameters.coinsFor(Boolean.TRUE.equals(attempt.getIsMandatory()));
        // The stored rewards include the streak bonuses and boosts frozen at closure. The legacy
        // daily-streak claim (V64) is read only to reproduce results closed before dual streaks.
        StreakRewards storedStreaks = legacyDailyStreaks.mergeInto(attempt.getId(),
                streaks.storedRewardsOf(attempt.getId()).orElse(StreakRewards.none()));
        AttemptOutcomeCalculator.Outcome previousBase = calculator.calculate(attempt, version, settings,
                parameters, new AttemptOutcomeCalculator.RevisionInput(baseline.effectiveQuality(),
                        attempt.getCorrectionAiUsageScore(), snapshotCoins, baseline.shares(),
                        baseline.minimumsWaived(), baseline.requiredMinimumsMet()));
        AttemptOutcomeCalculator.Outcome previous = withDimensionRowPrefix(
                calculator.applyStreaks(
                        previousBase.withStoredBoundaryFailure(attempt, version, result),
                        storedStreaks), baseline.dimensions());
        if (!reproduces(attempt, result, previous)) {
            markConflict(revision, "historical-inputs-do-not-reproduce-result");
            return false;
        }
        // Reproduce the baseline before freezing any new exclusion. Existing passing
        // attempts keep their historical entitlement when only their grade changes.
        if (result.getStatus() != AcademicResultStatus.PASSED) {
            rewardEligibility.suppressRepeatRewards(attempt);
        }
        GradeRevisionCalculation.Calculation calculation = resolution != null ? resolution.calculation() : null;
        List<ExperienceBreakdown.CriterionShare> proposedShares = calculation != null
                ? calculation.shares() : baseline.shares();
        boolean proposedDimensions = calculation != null ? calculation.dimensions() : baseline.dimensions();
        Boolean proposedMinimums = calculation != null && calculation.requiredMinimumsMet() != null
                ? calculation.requiredMinimumsMet() : baseline.requiredMinimumsMet();
        AttemptOutcomeCalculator.Outcome proposedBase = calculator.calculate(attempt, version, settings,
                parameters, new AttemptOutcomeCalculator.RevisionInput(revision.getQuality(),
                        attempt.getCorrectionAiUsageScore(), snapshotCoins, proposedShares,
                        revision.isMinimumsWaived(), proposedMinimums));
        StreakRewards proposedStreaks = streaks.recomputeAndReplace(attempt, proposedBase.verdict());
        AttemptOutcomeCalculator.Outcome proposed = withDimensionRowPrefix(
                calculator.applyStreaks(proposedBase, proposedStreaks), proposedDimensions);
        revision.recordPrevious(result.getScore(), result.getStatus(), attempt.getCoins(), attempt.getExperience());
        revision.recordProposed(proposed.effectiveScore(), proposed.verdict(), proposed.coins(), proposed.experience());
        LocalDateTime now = LocalDateTime.now(clock);
        result.setScore(proposed.effectiveScore());
        result.setStatus(proposed.verdict());
        result.setUpdatedAt(now);
        results.saveAndFlush(result);
        attempt.setCoins(proposed.coins());
        attempt.setExperience(proposed.experience());
        attempt.setUpdatedAt(now);
        attempts.saveAndFlush(attempt);
        experienceBreakdowns.replace(attempt.getId(), proposed.experienceBreakdown());
        progress.updateOnAttemptClosed(
                attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getStudentId());
        mark(revision, APPLIED);
        emitSourceMismatchIfDetected(attempt, revision, resolution);
        propagation.record(attempt, revision);
        LOGGER.info("GRADE_RECTIFICATION_APPLIED attemptId={} revision={} score={} verdict={} coins={} xp={}",
                attempt.getId(), revision.getSourceRevision(), proposed.effectiveScore(), proposed.verdict(),
                proposed.coins(), proposed.experience());
        return true;
    }

    /**
     * Tells whether the attempt closed because it expired, which is the only closure that keeps a partial result.
     *
     * @param attempt locked attempt
     * @return true for a failed attempt that expired
     */
    private static boolean holdsPartialResult(AttemptEntity attempt) {
        return attempt.getStatus() == AttemptStatus.FAILED
                && ClosureReason.EXPIRED.name().equals(attempt.getClosureReason());
    }

    /**
     * Moves the partial score of an expired attempt to the rectified grade. It awards nothing and keeps the
     * verdict, because the attempt did not complete: only the score the source announces changes.
     *
     * @param attempt locked attempt that expired
     * @param result its partial result
     * @param revision the revision being applied
     * @param baseline grade the stored score must come from
     * @param settings pinned challenge settings
     * @param resolution authoritative criteria calculation and mismatch status, or null
     * @return true when the score moved, false when it was left as a conflict
     */
    private boolean applyPartialRevision(AttemptEntity attempt, AttemptResultEntity result,
            AttemptGradeRevisionEntity revision, BigDecimal baseline, ChallengeSettings settings,
            AuthoritativeResolution resolution) {
        BigDecimal previous = partialScore(baseline, settings);
        if (result.getScore() == null || result.getScore().compareTo(previous) != 0) {
            markConflict(revision, "historical-inputs-do-not-reproduce-result");
            return false;
        }
        BigDecimal proposed = partialScore(revision.getQuality(), settings);
        revision.recordPrevious(result.getScore(), result.getStatus(), attempt.getCoins(), attempt.getExperience());
        revision.recordProposed(proposed, result.getStatus(), attempt.getCoins(), attempt.getExperience());
        result.setScore(proposed);
        result.setUpdatedAt(LocalDateTime.now(clock));
        results.saveAndFlush(result);
        progress.updateOnAttemptClosed(
                attempt.getStudentId(), attempt.getChallengeId(), attempt.getCourseId(), attempt.getStudentId());
        mark(revision, APPLIED);
        emitSourceMismatchIfDetected(attempt, revision, resolution);
        propagation.record(attempt, revision);
        LOGGER.info("GRADE_RECTIFICATION_APPLIED_TO_PARTIAL attemptId={} revision={} score={}",
                attempt.getId(), revision.getSourceRevision(), proposed);
        return true;
    }

    private BigDecimal partialScore(BigDecimal quality, ChallengeSettings settings) {
        return calculator.roundedPartialScore(calculator.challengeScoreFromRubricPercentage(quality, settings),
                settings);
    }

    private static boolean reproduces(AttemptEntity attempt, AttemptResultEntity result,
            AttemptOutcomeCalculator.Outcome previous) {
        return result.getScore() != null && attempt.getCoins() != null && attempt.getExperience() != null
                && result.getScore().compareTo(previous.effectiveScore()) == 0
                && result.getStatus() == previous.verdict()
                && attempt.getCoins().compareTo(previous.coins()) == 0
                && attempt.getExperience() == previous.experience();
    }

    // A practical compilation failure carries no quality and closes the attempt with a zero.
    // The query has no order, which is safe: a completed attempt has one graded receipt, because a later
    // correction with another grade fails in applyCorrection before its receipt is stored.
    private BigDecimal firstGrade(UUID attemptId) {
        return receipts.findByAttemptIdAndProcessed(attemptId, true).stream()
                .filter(receipt -> AttemptFactTransitions.CORRECTED.equals(receipt.getEventType())
                        && (receipt.getQuality() != null
                                || AttemptFactTransitions.NO_COMPILE.equals(receipt.getCorrectionStatus())))
                .map(receipt -> Objects.requireNonNullElse(receipt.getQuality(), BigDecimal.ZERO))
                .findFirst()
                .orElse(null);
    }

    private void markConflict(AttemptGradeRevisionEntity revision, String reason) {
        LOGGER.warn("GRADE_RECTIFICATION_CONFLICT attemptId={} revision={} reason={}",
                revision.getAttemptId(), revision.getSourceRevision(), reason);
        revision.markConflict(CONFLICT, reason, Instant.now(clock));
        revisions.save(revision);
        meters.counter(REVISIONS_METRIC, "status", CONFLICT).increment();
    }

    private void mark(AttemptGradeRevisionEntity revision, String status) {
        revision.changeApplicationStatus(status, Instant.now(clock));
        revisions.save(revision);
        meters.counter(REVISIONS_METRIC, "status", status).increment();
    }

    // Returned, not thrown: an exception would roll the evidence back (plan, section 6.5).
    private String recordConflict(UUID eventId, GradeRectificationFact fact, String source, String reason) {
        LOGGER.warn("GRADE_RECTIFICATION_CONFLICT attemptId={} revision={} eventId={} reason={}",
                fact.attemptId(), fact.gradeRevision(), eventId, reason);
        if (conflicts.existsByAttemptIdAndSourceEventIdAndReason(fact.attemptId(), eventId, reason)) {
            // A redelivered contradiction is already on record; one row of evidence is enough.
            return CONFLICT;
        }
        conflicts.save(AttemptGradeRevisionConflictEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(fact.attemptId())
                .source(source)
                .sourceRevision(fact.gradeRevision())
                .sourceEventId(eventId)
                .sourceAuditId(fact.auditId())
                .quality(fact.quality())
                .reason(reason)
                .detectedAt(Instant.now(clock))
                .build());
        meters.counter(REVISIONS_METRIC, "status", CONFLICT).increment();
        return CONFLICT;
    }

    private AttemptGradeRevisionEntity received(UUID eventId, GradeRectificationFact fact, String source) {
        AttemptGradeRevisionEntity revision = AttemptGradeRevisionEntity.builder()
                .id(UUID.randomUUID())
                .attemptId(fact.attemptId())
                .source(source)
                .sourceRevision(fact.gradeRevision())
                .sourceAuditId(fact.auditId())
                .sourceEventId(eventId)
                .previousQuality(fact.previousQuality())
                .quality(fact.quality())
                .reason(fact.reason())
                .performedByUserId(fact.performedByUserId())
                .rectifiedAt(fact.rectifiedAt())
                .minimumsWaived(fact.minimumsWaived())
                .requiredMinimumsMet(fact.requiredMinimumsMet())
                .receivedAt(Instant.now(clock))
                .applicationStatus(PENDING)
                .build();
        if (fact.criteria() != null && fact.criteriaValidationError() == null) {
            for (RectifiedCriterion criterion : fact.criteria()) {
                revision.addCriterion(toCriterionEntity(criterion));
            }
        }
        return revision;
    }

    private static AttemptGradeRevisionCriterionEntity toCriterionEntity(RectifiedCriterion criterion) {
        return AttemptGradeRevisionCriterionEntity.builder()
                .criterionId(criterion.criterionId())
                .kind(criterion.kind().name())
                .label(criterion.label())
                .weight(criterion.weight())
                .effectiveWeight(criterion.effectiveWeight())
                .score(criterion.score())
                .contribution(criterion.contribution())
                .minimum(criterion.minimum())
                .minimumMet(criterion.minimumMet())
                .notApplicable(criterion.notApplicable())
                .capped(criterion.capped())
                .source(criterion.source() == null ? null : criterion.source().name())
                .build();
    }

    private static boolean sameContent(AttemptGradeRevisionEntity stored, GradeRectificationFact fact) {
        return stored.getAttemptId().equals(fact.attemptId()) && sameSource(stored, fact)
                && (stored.getSourceEventId() == null
                        || stored.getPreviousQuality().compareTo(fact.previousQuality()) == 0)
                && sameCriteriaContent(stored, fact);
    }

    // The former grade is context only for rows adopted by the removed snapshot sweep, which stored Motor's baseline.
    private static boolean sameSource(AttemptGradeRevisionEntity stored, GradeRectificationFact fact) {
        return stored.getSourceRevision() == fact.gradeRevision()
                && stored.originalSourceQuality().compareTo(fact.quality()) == 0
                && stored.getSourceAuditId().equals(fact.auditId())
                && stored.getReason().equals(fact.reason())
                && stored.getPerformedByUserId().equals(fact.performedByUserId())
                && stored.isMinimumsWaived() == fact.minimumsWaived()
                && stored.getRectifiedAt().truncatedTo(ChronoUnit.MICROS)
                        .equals(fact.rectifiedAt().truncatedTo(ChronoUnit.MICROS));
    }

    private static boolean sameCriteriaContent(AttemptGradeRevisionEntity stored, GradeRectificationFact fact) {
        if (!Objects.equals(stored.originalSourceMinimumsMet(), fact.requiredMinimumsMet())) {
            return false;
        }
        boolean storedInvalidCriteria = stored.getConflictReason() != null
                && stored.getConflictReason().startsWith(INVALID_CRITERIA_PREFIX);
        boolean factInvalidCriteria = fact.criteriaValidationError() != null;
        if (storedInvalidCriteria != factInvalidCriteria) {
            return false;
        }
        if (factInvalidCriteria) {
            return true;
        }
        List<AttemptGradeRevisionCriterionEntity> storedCriteria = stored.getCriteria() == null
                ? List.of() : stored.getCriteria();
        List<RectifiedCriterion> factCriteria = fact.criteria() == null ? List.of() : fact.criteria();
        if (storedCriteria.size() != factCriteria.size()) {
            return false;
        }
        if (storedCriteria.isEmpty()) {
            return true;
        }
        Map<String, AttemptGradeRevisionCriterionEntity> byId = storedCriteria.stream()
                .collect(Collectors.toMap(AttemptGradeRevisionCriterionEntity::getCriterionId, Function.identity()));
        for (RectifiedCriterion item : factCriteria) {
            AttemptGradeRevisionCriterionEntity existing = byId.get(item.criterionId());
            if (existing == null || !sameCriterion(existing, item)) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameCriterion(AttemptGradeRevisionCriterionEntity stored, RectifiedCriterion fact) {
        String factSource = fact.source() == null ? null : fact.source().name();
        return Objects.equals(stored.getKind(), fact.kind().name())
                && Objects.equals(stored.getLabel(), fact.label())
                && sameDecimal(stored.getWeight(), fact.weight())
                && sameDecimal(stored.getEffectiveWeight(), fact.effectiveWeight())
                && sameDecimal(stored.getScore(), fact.score())
                && sameDecimal(stored.getContribution(), fact.contribution())
                && sameDecimal(stored.getMinimum(), fact.minimum())
                && Objects.equals(stored.getMinimumMet(), fact.minimumMet())
                && stored.isNotApplicable() == fact.notApplicable()
                && Objects.equals(stored.getCapped(), fact.capped())
                && Objects.equals(stored.getSource(), factSource);
    }

    private static boolean sameDecimal(BigDecimal left, BigDecimal right) {
        return (left == null && right == null)
                || (left != null && right != null && left.compareTo(right) == 0);
    }

    private static GradeRectificationFact normalizeForAuthority(GradeRectificationFact fact, ChallengeType authority) {
        if (authority != ChallengeType.PRACTICAL) {
            if (fact.criteria() != null || fact.requiredMinimumsMet() != null
                    || fact.criteriaValidationError() != null) {
                LOGGER.warn("GRADE_RECTIFICATION_NEW_FIELDS_IGNORED attemptId={} owner={} revision={}",
                        fact.attemptId(), authority, fact.gradeRevision());
                return new GradeRectificationFact(fact.attemptId(), fact.gradeRevision(), fact.previousQuality(),
                        fact.quality(), fact.auditId(), fact.reason(), fact.performedByUserId(),
                        fact.rectifiedAt(), fact.minimumsWaived(), null, null, null);
            }
            return fact;
        }
        if (fact.criteriaValidationError() != null) {
            return fact;
        }
        if (fact.criteria() == null) {
            if (fact.requiredMinimumsMet() != null) {
                LOGGER.warn("GRADE_RECTIFICATION_MINIMUMS_WITHOUT_CRITERIA_IGNORED attemptId={} revision={}",
                        fact.attemptId(), fact.gradeRevision());
                return new GradeRectificationFact(fact.attemptId(), fact.gradeRevision(), fact.previousQuality(),
                        fact.quality(), fact.auditId(), fact.reason(), fact.performedByUserId(),
                        fact.rectifiedAt(), fact.minimumsWaived(), null, null, null);
            }
            return fact;
        }
        String criteriaError = RectifiedCriterion.validateAll(fact.criteria());
        if (criteriaError != null) {
            return new GradeRectificationFact(fact.attemptId(), fact.gradeRevision(), fact.previousQuality(),
                    fact.quality(), fact.auditId(), fact.reason(), fact.performedByUserId(),
                    fact.rectifiedAt(), fact.minimumsWaived(), null, fact.requiredMinimumsMet(), criteriaError);
        }
        if (fact.requiredMinimumsMet() != null
                && fact.criteria().stream().allMatch(item -> item.kind() == RectifiedCriterion.Kind.DIMENSION)) {
            LOGGER.warn("GRADE_RECTIFICATION_DIMENSION_MINIMUMS_IGNORED attemptId={} revision={}",
                    fact.attemptId(), fact.gradeRevision());
            return new GradeRectificationFact(fact.attemptId(), fact.gradeRevision(), fact.previousQuality(),
                    fact.quality(), fact.auditId(), fact.reason(), fact.performedByUserId(),
                    fact.rectifiedAt(), fact.minimumsWaived(), fact.criteria(), null, null);
        }
        return fact;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static void validate(GradeRectificationFact fact) {
        if (fact.attemptId() == null || fact.gradeRevision() < FIRST_RECTIFICATION) {
            throw new IllegalArgumentException("Grade rectification needs an attempt and a revision of two or more");
        }
        requireQuality(fact.previousQuality());
        requireQuality(fact.quality());
        if (fact.auditId() == null || isBlank(fact.reason()) || isBlank(fact.performedByUserId())
                || fact.rectifiedAt() == null) {
            throw new IllegalArgumentException("Grade rectification needs its audit, reason, actor and date");
        }
        UUID.fromString(fact.auditId());
    }

    private static void requireQuality(BigDecimal quality) {
        if (quality == null || quality.signum() < 0 || quality.compareTo(MAX_QUALITY) > 0
                || quality.stripTrailingZeros().scale() > MAX_SCALE) {
            throw new IllegalArgumentException("Rectified quality must be between 0 and 100 with two decimals");
        }
    }

    private static boolean isBlank(String value) {
        return Objects.requireNonNullElse(value, "").isBlank();
    }

    private AuthoritativeResolution resolveAuthoritativeCalculation(AttemptGradeRevisionEntity revision) {
        List<AttemptGradeRevisionCriterionEntity> rows = revision.getCriteria();
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        GradeRevisionCalculation.Calculation calculation = GradeRevisionCalculation.calculate(rows);
        boolean alreadyMismatch = revision.isSourceMismatch();
        revision.applyMotorCalculation(calculation.quality(), calculation.requiredMinimumsMet());
        boolean newMismatch = !alreadyMismatch && revision.isSourceMismatch();
        return new AuthoritativeResolution(calculation, newMismatch);
    }

    private void emitSourceMismatchIfDetected(AttemptEntity attempt, AttemptGradeRevisionEntity revision,
            AuthoritativeResolution resolution) {
        if (resolution == null || !resolution.newMismatch()) {
            return;
        }
        GradeRevisionCalculation.Calculation calculation = resolution.calculation();
        LOGGER.warn("GRADE_RECTIFICATION_SOURCE_MISMATCH attemptId={} revision={} sourceQuality={} "
                        + "calculatedQuality={} sourceMinimumsMet={} calculatedMinimumsMet={}",
                attempt.getId(), revision.getSourceRevision(),
                revision.originalSourceQuality(), calculation.quality(),
                revision.originalSourceMinimumsMet(), calculation.requiredMinimumsMet());
        meters.counter(SOURCE_MISMATCH_METRIC).increment();
    }

    private static AttemptOutcomeCalculator.Outcome withDimensionRowPrefix(
            AttemptOutcomeCalculator.Outcome outcome, boolean dimensions) {
        if (!dimensions || outcome == null || outcome.experienceBreakdown() == null) {
            return outcome;
        }
        ExperienceBreakdown breakdown = outcome.experienceBreakdown();
        List<ExperienceBreakdown.Row> mappedRows = breakdown.rows().stream()
                .map(row -> row.rowId().startsWith(CRITERION_ROW_PREFIX)
                        ? new ExperienceBreakdown.Row(
                                DIMENSION_ROW_PREFIX + row.rowId().substring(CRITERION_ROW_PREFIX.length()),
                                row.xpAwarded())
                        : row)
                .toList();
        ExperienceBreakdown mapped = new ExperienceBreakdown(
                breakdown.total(), breakdown.totalCoinsAwarded(), mappedRows, breakdown.modifiers());
        return new AttemptOutcomeCalculator.Outcome(
                outcome.effectiveScore(), outcome.verdict(), outcome.coins(), outcome.experience(), mapped);
    }

    private record AuthoritativeResolution(
            GradeRevisionCalculation.Calculation calculation,
            boolean newMismatch) {
    }

    /** Source grade and effective state the next revision replaces.
     * @param sourceQuality quality reported by the source for continuity checks, null when unknown
     * @param effectiveQuality quality applied by Motor for reproducing the stored result, null when unknown
     * @param minimumsWaived the current result was calculated without the required minimums veto
     * @param requiredMinimumsMet revision-level minimums compliance of the current result, or null
     * @param shares rubric or dimension contributions of the current result
     * @param dimensions whether {@code shares} use the {@code dimension-} XP row prefix
     */
    private record Baseline(
            BigDecimal sourceQuality,
            BigDecimal effectiveQuality,
            boolean minimumsWaived,
            Boolean requiredMinimumsMet,
            List<ExperienceBreakdown.CriterionShare> shares,
            boolean dimensions) {
    }
}
