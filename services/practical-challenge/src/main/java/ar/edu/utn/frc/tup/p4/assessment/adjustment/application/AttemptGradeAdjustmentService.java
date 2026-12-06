package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentCriteriaDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentManualGradingException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentStaleException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.PublishedGrade;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Grade adjustments of an attempt that a professor already corrected.
 *
 * <p>The automatic correction is revision 1 and is never changed. Each confirmed adjustment appends
 * the next revision, with the grade it replaces. The base of revision 2 is the grade the Motor
 * closed the attempt with: the first graded correction announced as {@code CHALLENGE_CORRECTED}
 * ({@code COMPLETED} with its quality, or {@code NO_COMPILE} as 0.00), never a correction without
 * a grade nor a later one (Motor contract v0.3, section 4.3). Each later revision replaces the
 * grade of the one before it. Every adjustment queues the {@code CHALLENGE_GRADE_RECTIFIED} event
 * for the Motor in the same transaction; the platform event outbox retries it until Kafka accepts it
 * (Motor contract v0.3, sections 4.3 and 5).
 *
 * <p>An attempt of a global plan that the Motor closed with failed required minimums fails whatever its
 * grade. An adjustment may waive those minimums: the Motor then takes the verdict of that revision from the
 * grade alone. The waiver belongs to each revision, so a later adjustment without it applies the minimums
 * again, and the original fact {@code required_minimums_met = false} never changes.
 */
@Service
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.CompareObjectsWithEquals"})
public class AttemptGradeAdjustmentService {

    /** Grading modes whose grade the teacher sets in the Motor, so this service does not adjust them. */
    private static final Set<String> MOTOR_GRADED_MODES = Set.of("MANUAL", "MIXED");

    /** Revision of the automatic correction, which no adjustment replaces. */
    public static final int CORRECTION_REVISION = 1;

    /**
     * Grade of a final correction closed without quality, such as NO_COMPILE. It counts as 0.00 in
     * the grade history, as agreed with the Motor (G09); the correction's own quality stays null.
     */
    public static final BigDecimal NO_QUALITY_SOURCE_GRADE =
            BigDecimal.ZERO.setScale(GradeAdjustmentRules.MAX_QUALITY_DECIMALS);

    /** Persistence of the adjustments. */
    private final AttemptGradeAdjustmentRepository adjustments;

    /** Stored corrections, to find the final one an adjustment modifies. */
    private final EngineCorrectionJpaRepository corrections;

    /** Time source for the confirmation instant. */
    private final Clock clock;

    /** Queue of the events for the Motor. */
    private final EventPublisher events;

    /** Resolves frozen original criteria or dimensions when no prior criteria revision exists. */
    private final GradeAdjustmentBaselineProvider baselineProvider;

    /** Whether criterion and dimension grade adjustments are enabled. */
    private final boolean criteriaEnabled;

    /**
     * Creates the service.
     * @param repository persistence of the adjustments
     * @param correctionRepository stored corrections
     * @param timeSource time source
     * @param eventPublisher queue of the events for the Motor
     */
    public AttemptGradeAdjustmentService(AttemptGradeAdjustmentRepository repository,
            EngineCorrectionJpaRepository correctionRepository, Clock timeSource, EventPublisher eventPublisher) {
        this(repository, correctionRepository, timeSource, eventPublisher, null, true);
    }

    /**
     * Creates the service with criterion/dimension baseline resolution and feature flag.
     * @param repository persistence of the adjustments
     * @param correctionRepository stored corrections
     * @param timeSource time source
     * @param eventPublisher queue of the events for the Motor
     * @param frozenBaselineProvider provider of frozen original baselines
     * @param isCriteriaEnabled whether criterion and dimension rectifications are enabled
     */
    @Autowired
    public AttemptGradeAdjustmentService(AttemptGradeAdjustmentRepository repository,
            EngineCorrectionJpaRepository correctionRepository, Clock timeSource, EventPublisher eventPublisher,
            GradeAdjustmentBaselineProvider frozenBaselineProvider,
            @Value("${app.grade-adjustments.criteria.enabled:true}") boolean isCriteriaEnabled) {
        this.adjustments = repository;
        this.corrections = correctionRepository;
        this.clock = timeSource;
        this.events = eventPublisher;
        this.baselineProvider = frozenBaselineProvider;
        this.criteriaEnabled = isCriteriaEnabled;
    }

    /**
     * Confirms a new grade for an attempt, appending the next revision and queueing its event for the Motor.
     * @param attemptId the attempt
     * @param professorId the professor who confirms the grade, from the gateway
     * @param command the new grade, the reason, the optional cited code review and the minimums waiver
     * @return the stored adjustment
     * @throws ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException if a
     *         field is invalid, or the minimums are waived on an attempt the Motor did not close with failed minimums
     * @throws GradeAdjustmentManualGradingException if the Motor grades the attempt by hand ({@code MANUAL} or
     *         {@code MIXED}); an attempt whose mode is unknown is not refused here, the Motor refuses it itself
     * @throws GradeAdjustmentConflictException if the attempt has neither a final correction nor a grade announced
     *         to the Motor (an inline attempt has only the announced grade), or the first adjustment
     *         has no graded correction announced to the Motor to start from; the announcement records its grade
     *         under the attempt row lock, not under the adjustment lock, so an adjustment that reads while that
     *         announcement is still uncommitted answers this too, and a retry succeeds
     */
    @Transactional
    public GradeAdjustment adjust(String attemptId, String professorId, AdjustCommand command) {
        return adjustOn(attemptId, professorId, command, null, GradeAdjustmentOrigin.MANUAL);
    }

    /**
     * Confirms a new grade like {@link #adjust}, but only when the grade the caller decided on is still the
     * current one once the attempt lock is held. The check runs under the lock, so an adjustment that commits
     * between the caller's read and this call is never overwritten, and two callers that decided on the same
     * grade append a single revision.
     * @param attemptId the attempt
     * @param professorId the professor who confirms the grade, from the gateway
     * @param command the new grade, the reason, the optional cited code review and the minimums waiver
     * @param expectedRevision the revision the caller read and decided on
     * @return the stored adjustment
     * @throws GradeAdjustmentStaleException if the current revision is not the expected one
     */
    @Transactional
    public GradeAdjustment adjustIfCurrent(String attemptId, String professorId, AdjustCommand command,
            int expectedRevision) {
        return adjustIfCurrent(attemptId, professorId, command, expectedRevision, GradeAdjustmentOrigin.MANUAL);
    }

    /**
     * Confirms a new grade like {@link #adjustIfCurrent(String, String, AdjustCommand, int)}, with an origin that
     * says who appended the revision. The origin is local audit: the event to the Motor keeps its shape.
     * @param attemptId the attempt
     * @param professorId the professor who confirms the grade, from the gateway
     * @param command the new grade, the reason, the optional cited code review and the minimums waiver
     * @param expectedRevision the revision the caller read and decided on
     * @param origin who appends the revision
     * @return the stored adjustment
     * @throws GradeAdjustmentStaleException if the current revision is not the expected one
     */
    @Transactional
    public GradeAdjustment adjustIfCurrent(String attemptId, String professorId, AdjustCommand command,
            int expectedRevision, GradeAdjustmentOrigin origin) {
        return adjustOn(attemptId, professorId, command, expectedRevision, origin);
    }

    /**
     * Confirms a criterion or dimension grade adjustment for an attempt, using the expected revision from the
     * command.
     * @param attemptId the attempt
     * @param professorId the professor who confirms the grade, from the gateway
     * @param command the criteria or dimensions edits, mandatory reason, optional cited review, waiver and
     *        expected revision
     * @return the stored adjustment with its full immutable criteria/dimension snapshot
     */
    @Transactional
    public GradeAdjustment adjustCriteria(String attemptId, String professorId, CriteriaCommand command) {
        return adjustCriteriaOn(attemptId, professorId, command, command.expectedRevision());
    }

    /**
     * Confirms a criterion or dimension grade adjustment for an attempt when the current revision matches
     * {@code expectedRevision}.
     * @param attemptId the attempt
     * @param professorId the professor who confirms the grade, from the gateway
     * @param command the criteria or dimensions edits, mandatory reason, optional cited review and waiver
     * @param expectedRevision the revision the caller read and decided on
     * @return the stored adjustment with its full immutable criteria/dimension snapshot
     */
    @Transactional
    public GradeAdjustment adjustCriteria(String attemptId, String professorId, CriteriaCommand command,
            int expectedRevision) {
        return adjustCriteriaOn(attemptId, professorId, command, expectedRevision);
    }

    /**
     * Confirms a criterion or dimension grade adjustment when the current revision matches
     * {@code expectedRevision}.
     * @param attemptId the attempt
     * @param professorId the professor who confirms the grade, from the gateway
     * @param command the criteria or dimensions edits, mandatory reason, optional cited review and waiver
     * @param expectedRevision the revision the caller read and decided on
     * @return the stored adjustment with its full immutable criteria/dimension snapshot
     * @throws GradeAdjustmentStaleException if the current revision is not the expected one
     */
    @Transactional
    public GradeAdjustment adjustIfCurrent(String attemptId, String professorId, CriteriaCommand command,
            int expectedRevision) {
        return adjustCriteriaOn(attemptId, professorId, command, expectedRevision);
    }

    private GradeAdjustment adjustOn(String attemptId, String professorId, AdjustCommand command,
            Integer expectedRevision, GradeAdjustmentOrigin origin) {
        BigDecimal quality = command.quality();
        String reason = GradeAdjustmentRules.reasonText(command.reason());
        List<FieldIssue> issues = new ArrayList<>(GradeAdjustmentRules.qualityIssues(quality));
        issues.addAll(GradeAdjustmentRules.reasonIssues(reason));
        UUID codeReviewId = command.codeReviewId();
        if (codeReviewId != null && !adjustments.isPublishedReviewOf(attemptId, codeReviewId)) {
            issues.add(new FieldIssue(GradeAdjustmentRules.CODE_REVIEW_ID, PracticalErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of()));
        }
        GradeAdjustmentRules.ensureValid(issues);
        if (adjustments.findGradingMode(attemptId).filter(MOTOR_GRADED_MODES::contains).isPresent()) {
            throw new GradeAdjustmentManualGradingException();
        }

        Base base = beginRevision(attemptId);
        int currentRevision = base.latest().map(GradeAdjustment::gradeRevision).orElse(CORRECTION_REVISION);
        if (expectedRevision != null && currentRevision != expectedRevision) {
            throw new GradeAdjustmentStaleException(currentRevision);
        }
        GradeAdjustmentRules.ensureValid(GradeAdjustmentRules.waiverIssues(command.minimumsWaived(),
                adjustments.findPublishedGrade(attemptId).map(PublishedGrade::requiredMinimumsMet).orElse(null)));
        return appendRevision(attemptId, professorId, base,
                new Revision(quality, reason, codeReviewId, origin, null, command.minimumsWaived()));
    }

    private GradeAdjustment adjustCriteriaOn(String attemptId, String professorId, CriteriaCommand command,
            Integer expectedRevisionOverride) {
        if (!criteriaEnabled) {
            throw new GradeAdjustmentCriteriaDisabledException();
        }
        CriteriaCommand effective = expectedRevisionOverride == null
                ? command
                : new CriteriaCommand(command.quality(), command.criteria(), command.dimensions(),
                        command.reason(), command.codeReviewId(), command.minimumsWaived(), expectedRevisionOverride);
        List<FieldIssue> issues = new ArrayList<>(CriteriaCommandValidator.structureIssues(effective));
        UUID codeReviewId = effective.codeReviewId();
        if (codeReviewId != null && !adjustments.isPublishedReviewOf(attemptId, codeReviewId)) {
            issues.add(new FieldIssue(GradeAdjustmentRules.CODE_REVIEW_ID, PracticalErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of()));
        }
        GradeAdjustmentRules.ensureValid(issues);
        if (adjustments.findGradingMode(attemptId).filter(MOTOR_GRADED_MODES::contains).isPresent()) {
            throw new GradeAdjustmentManualGradingException();
        }

        Base base = beginRevision(attemptId);
        int currentRevision = base.latest().map(GradeAdjustment::gradeRevision).orElse(CORRECTION_REVISION);
        if (effective.expectedRevision() != currentRevision) {
            throw new GradeAdjustmentStaleException(currentRevision);
        }

        CriterionGradeMath.Result calculated = CriteriaAdjustmentPlanner.resolveAndPlan(
                attemptId, base.correctionId(), effective, adjustments, baselineProvider);
        GradeAdjustmentRules.ensureValid(GradeAdjustmentRules.waiverIssues(effective.minimumsWaived(),
                adjustments.findPublishedGrade(attemptId).map(PublishedGrade::requiredMinimumsMet).orElse(null)));
        return appendRevision(attemptId, professorId, base, new Revision(
                calculated.quality(), effective.reason().strip(), codeReviewId, GradeAdjustmentOrigin.MANUAL, null,
                effective.minimumsWaived(),
                new CriteriaSnapshot(calculated.requiredMinimumsMet(), calculated.criteria())));
    }

    /**
     * Locks the attempt and reads the base a new revision starts from: the newest adjustment or, when there is
     * none, the grade announced to the Motor. Must run inside the transaction that appends the revision, so the
     * lock is held until the revision commits.
     * @param attemptId the attempt
     * @return the base of the next revision
     * @throws GradeAdjustmentConflictException if the attempt has no graded correction announced to the Motor,
     *         or is pinned to a plan whose announced grade is not the original global publication
     */
    public Base beginRevision(String attemptId) {
        UUID baseId = adjustmentSource(attemptId).orElse(null);
        adjustments.lockAttempt(attemptId);
        Optional<PublishedGrade> published = adjustments.findPublishedGrade(attemptId);
        if (baseId == null && published.isEmpty()) {
            throw new GradeAdjustmentConflictException("The attempt has no final correction to adjust.");
        }
        Optional<GradeAdjustment> latest = adjustments.findLatest(attemptId);
        BigDecimal previous = latest.map(GradeAdjustment::quality)
                .or(() -> published.map(PublishedGrade::quality))
                .orElseThrow(() -> new GradeAdjustmentConflictException(
                        "The attempt has no graded correction announced to the Motor to adjust."));
        UUID correctionId = published.map(PublishedGrade::correctionId).orElse(baseId);
        if (adjustments.planPinned(attemptId) && !baseId.equals(correctionId)) {
            throw new GradeAdjustmentConflictException("The announced grade does not belong to the original global publication.");
        }
        return new Base(latest, previous, correctionId);
    }

    /**
     * Appends the next revision on a base read by {@link #beginRevision} and queues its event for the Motor, in
     * the same transaction.
     * @param attemptId the attempt
     * @param professorId the professor, or the caller who started the recalculation
     * @param base the base read under the attempt lock
     * @param revision the new grade and its origin
     * @return the stored adjustment
     */
    public GradeAdjustment appendRevision(String attemptId, String professorId, Base base, Revision revision) {
        CriteriaSnapshot snapshot = revision.snapshot();
        boolean criteriaRevision = snapshot != null;
        Boolean requiredMinimumsMet = criteriaRevision ? snapshot.requiredMinimumsMet() : null;
        List<GradeAdjustmentCriterion> criteria = criteriaRevision ? snapshot.criteria() : List.of();

        GradeAdjustment adjustment = new GradeAdjustment(UUID.randomUUID(), attemptId,
                adjustments.nextRevision(attemptId), base.previous(),
                revision.quality().setScale(GradeAdjustmentRules.MAX_QUALITY_DECIMALS, RoundingMode.UNNECESSARY),
                revision.reason(), professorId, clock.instant(), base.correctionId(), revision.codeReviewId(),
                revision.origin(), revision.recalculationId(), revision.minimumsWaived(),
                requiredMinimumsMet, criteriaRevision, criteria);
        adjustments.insert(adjustment);
        events.publishGradeRectified(CriteriaAdjustmentPlanner.toPayload(adjustment));
        return adjustment;
    }

    /**
     * Reads the first graded correction announced to the Motor, the grade the Motor closes the attempt with.
     * @param attemptId the attempt
     * @return the announced grade, or empty when no graded correction was announced
     */
    @Transactional(readOnly = true)
    public Optional<PublishedGrade> announced(String attemptId) {
        return adjustments.findPublishedGrade(attemptId);
    }

    /**
     * Reads the newest adjustment of an attempt.
     * @param attemptId the attempt
     * @return the adjustment, or empty when the attempt has none
     */
    @Transactional(readOnly = true)
    public Optional<GradeAdjustment> latest(String attemptId) {
        return adjustments.findLatest(attemptId);
    }

    /**
     * Reads the grade the attempt currently has: the newest adjustment or, when no adjustment exists, the
     * graded correction announced to the Motor (the final correction while none was announced). A final
     * correction without quality counts as {@link #NO_QUALITY_SOURCE_GRADE}.
     * @param attemptId the attempt
     * @return the current revision, its grade, the announced minimum fact and the adjustments, newest first
     */
    @Transactional(readOnly = true)
    public GradeView view(String attemptId) {
        List<GradeAdjustment> history = adjustments.findAll(attemptId);
        Optional<PublishedGrade> published = adjustments.findPublishedGrade(attemptId);
        Boolean requiredMinimumsMet = history.stream()
                .map(GradeAdjustment::requiredMinimumsMet)
                .filter(Objects::nonNull)
                .findFirst()
                .or(() -> published.map(PublishedGrade::requiredMinimumsMet))
                .orElse(null);
        if (history.isEmpty()) {
            BigDecimal quality = published.map(PublishedGrade::quality)
                    .or(() -> finalCorrection(attemptId).map(AttemptGradeAdjustmentService::sourceGrade)).orElse(null);
            return new GradeView(attemptId, CORRECTION_REVISION, quality, requiredMinimumsMet, history);
        }
        GradeAdjustment newest = history.get(0);
        return new GradeView(attemptId, newest.gradeRevision(), newest.quality(), requiredMinimumsMet, history);
    }

    /**
     * Reads the grade a final correction counts for in the history.
     * @param correction the final correction
     * @return its quality, or {@link #NO_QUALITY_SOURCE_GRADE} when it has none
     */
    private static BigDecimal sourceGrade(EngineCorrectionEntity correction) {
        return correction.getQuality() == null ? NO_QUALITY_SOURCE_GRADE : correction.getQuality();
    }

    private Optional<EngineCorrectionEntity> finalCorrection(String attemptId) {
        if (adjustments.planPinned(attemptId)) {
            return Optional.empty();
        }
        return corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(attemptId,
                EngineCorrectionStatus.PARTIAL);
    }

    /**
     * Reads the correction an adjustment is based on. An inline attempt is graded by rules and has no
     * correction row, so its base is only the grade announced to the Motor and the source is empty. A plan
     * attempt whose delivery did not compile has no plan publication: its base is the NO_COMPILE correction the
     * plan compilation closure announced.
     * @param attemptId the attempt
     * @return the global plan publication, the plan compilation closure or the final correction, empty when
     *         the attempt has none
     * @throws GradeAdjustmentConflictException if the attempt is pinned to a plan that was neither published nor
     *         closed as a compilation failure
     */
    private Optional<UUID> adjustmentSource(String attemptId) {
        if (adjustments.planPinned(attemptId)) {
            return Optional.of(adjustments.findPlanPublication(attemptId)
                    .or(() -> adjustments.findPlanCompilationClosure(attemptId)).orElseThrow(
                    () -> new GradeAdjustmentConflictException(
                            "The attempt has no published global plan correction to adjust.")));
        }
        return finalCorrection(attemptId).map(EngineCorrectionEntity::getId);
    }

    /**
     * The new grade a professor confirms.
     *
     * @param quality the grade, 0 to 100 with at most two decimals
     * @param reason why the grade changes, trimmed and at most 2000 characters; null or blank stores the
     *        fixed standard text
     * @param codeReviewId the published code review the grade relies on, or null
     * @param minimumsWaived whether the professor waives the failed required minimums of the attempt
     */
    public record AdjustCommand(BigDecimal quality, String reason, UUID codeReviewId, boolean minimumsWaived) {
    }

    /**
     * Criterion or dimension edits a professor confirms on a specific revision.
     *
     * @param quality must be {@code null} when criteria or dimensions are sent
     * @param criteria edited criterion scores, or {@code null} when editing dimensions
     * @param dimensions edited dimension scores, or {@code null} when editing criteria
     * @param reason mandatory non-blank justification, trimmed and at most 2000 code points
     * @param codeReviewId the published code review the grade relies on, or null
     * @param minimumsWaived whether the professor waives the failed required minimums of the attempt
     * @param expectedRevision the grade revision the professor decided on
     */
    @SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
    public record CriteriaCommand(BigDecimal quality, List<CriterionScoreEdit> criteria,
            List<DimensionScoreEdit> dimensions, String reason, UUID codeReviewId, boolean minimumsWaived,
            Integer expectedRevision) {

        /** Preserves list immutability without rejecting null entries before validation. */
        public CriteriaCommand {
            if (criteria != null) {
                criteria = Collections.unmodifiableList(new ArrayList<>(criteria));
            }
            if (dimensions != null) {
                dimensions = Collections.unmodifiableList(new ArrayList<>(dimensions));
            }
        }
    }

    /**
     * One edited criterion score in a {@link CriteriaCommand}.
     *
     * @param criterionId the criterion identifier
     * @param score the new percentage score (0 to 100, at most 2 decimals)
     */
    public record CriterionScoreEdit(String criterionId, BigDecimal score) {
    }

    /**
     * One edited dimension score in a {@link CriteriaCommand}.
     *
     * @param dimension the dimension name
     * @param score the new percentage score (0 to 100, at most 2 decimals)
     */
    public record DimensionScoreEdit(String dimension, BigDecimal score) {
    }

    /**
     * Snapshot metadata attached to a criteria-based {@link Revision}.
     *
     * @param requiredMinimumsMet whether all applicable criteria with a minimum met it, or {@code null}
     * @param criteria immutable list of calculated criterion or dimension rows
     */
    @SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
    public record CriteriaSnapshot(Boolean requiredMinimumsMet, List<GradeAdjustmentCriterion> criteria) {

        /** Enforces an immutable criteria list. */
        public CriteriaSnapshot {
            criteria = criteria == null ? List.of() : List.copyOf(criteria);
        }
    }

    /**
     * The base a new revision starts from, read under the attempt lock.
     *
     * @param latest the newest adjustment, or empty when the attempt has none
     * @param previous the grade the new revision replaces: the newest adjustment's, else the announced grade
     * @param correctionId the correction the new revision modifies, or null for an inline attempt
     */
    public record Base(Optional<GradeAdjustment> latest, BigDecimal previous, UUID correctionId) {
    }

    /**
     * The grade and origin of a new revision.
     *
     * @param quality the new grade, 0 to 100 with at most two decimals
     * @param reason why the grade changes
     * @param codeReviewId the cited published code review, or null
     * @param origin who appends the revision
     * @param recalculationId the recalculation that appends it, or null when it is manual
     * @param minimumsWaived whether this manual revision waives failed required minimums
     * @param snapshot optional criteria/dimension snapshot when this is a criteria revision
     */
    public record Revision(BigDecimal quality, String reason, UUID codeReviewId, GradeAdjustmentOrigin origin,
            UUID recalculationId, boolean minimumsWaived, CriteriaSnapshot snapshot) {

        /**
         * Compatibility constructor for global revisions without a criteria snapshot.
         *
         * @param newQuality the new grade
         * @param adjustmentReason why the grade changes
         * @param reviewId the cited published code review, or null
         * @param revisionOrigin who appends the revision
         * @param recalculation the recalculation id, or null
         * @param waived whether failed required minimums are waived
         */
        public Revision(BigDecimal newQuality, String adjustmentReason, UUID reviewId,
                GradeAdjustmentOrigin revisionOrigin, UUID recalculation, boolean waived) {
            this(newQuality, adjustmentReason, reviewId, revisionOrigin, recalculation, waived, null);
        }
    }

    /**
     * The grade an attempt currently has.
     *
     * @param attemptId the attempt
     * @param currentRevision the revision of the current grade, 1 for the automatic correction
     * @param currentQuality the current grade, or {@link AttemptGradeAdjustmentService#NO_QUALITY_SOURCE_GRADE}
     *        when the final correction has none
     * @param requiredMinimumsMet the effective minimum compliance: the newest revision's non-null
     *        {@code requiredMinimumsMet} override (inherited across subsequent global revisions), or the
     *        original global plan fact announced to the Motor when no criteria revision introduced an override
     * @param adjustments the adjustments, newest first
     */
    public record GradeView(String attemptId, int currentRevision, BigDecimal currentQuality,
            Boolean requiredMinimumsMet, List<GradeAdjustment> adjustments) {
    }
}
