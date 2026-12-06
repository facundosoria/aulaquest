package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.Base;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.Revision;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTypeGate;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanAttemptPinEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmProjectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingRecalculationItemKey;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.GradingRecalculationRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanAttemptPinJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmProjectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanSelectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingRecalculationItemJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingRecalculationJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Problem;
import ar.edu.utn.frc.tup.p4.services.GradingRecalculationCompatibility.Snapshot;

import lombok.extern.slf4j.Slf4j;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Bulk grade recalculation of one challenge row, arithmetic only (challenge-pools.md, section 7.3).
 *
 * <p>The published AUTOMATIC attempts of the row are recalculated with a new plan version from the item results
 * that their original run already accepted. No code runs, no LLM is called and the sandbox is never touched. A
 * version that would need any of that is rejected, see {@link GradingRecalculationCompatibility}.
 *
 * <p>Each attempt is processed in its own transaction, under the attempt lock. The grade history is never edited:
 * a changed grade appends a revision with origin {@code RECALCULATION}, and the event for the Motor is queued in the
 * same transaction. A newest manual revision is never overwritten: that attempt becomes a conflict, which the
 * teacher resolves with {@link #resolve}.
 */
@Slf4j
@Service
@SuppressWarnings("PMD.CommentSize")
public class GradingRecalculationService {

    /** Parses the stored plan documents, as the plan services do. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Skip reason of an attempt whose original run does not exist. */
    public static final String SKIP_NO_ORIGINAL_RUN = "NO_ORIGINAL_RUN";

    /** Skip reason of an attempt whose original results do not resolve to a grade under the target version. */
    public static final String SKIP_NOT_CALCULABLE = "NOT_CALCULABLE";

    /** Skip reason of an attempt whose announced grade does not allow a new revision. */
    public static final String SKIP_BASE_UNAVAILABLE = "BASE_NOT_ANNOUNCED";

    /** Resolution that keeps the manual grade and appends nothing. */
    public static final String KEEP_MANUAL = "KEEP_MANUAL";

    /** Resolution that appends the recalculated grade as a new revision. */
    public static final String TAKE_RECALCULATED = "TAKE_RECALCULATED";

    /** Reason of a rejection for a plan version of another challenge row. */
    private static final String NOT_OWN_VERSION = "The plan version does not belong to this challenge";

    /** Reason of a rejection for a plan version that is not the active one. */
    private static final String NOT_ACTIVE_VERSION = "The plan version is not the active version of the challenge";

    /** Reason of a rejection for a plan version that cannot recalculate the graded attempts. */
    private static final String INCOMPATIBLE = "The plan version cannot recalculate the graded attempts";

    /** Reason of a rejection for a missing or blank reason. */
    private static final String REASON_REQUIRED = "The reason of the recalculation is required";

    /** Longest reason a recalculation keeps, as V111 declares it. */
    private static final int REASON_MAX_LENGTH = 1000;

    /** Message of an attempt outcome that is not in the recalculation. */
    private static final String NOT_IN_RECALCULATION = "The attempt is not part of the recalculation";

    /** Message of a recalculation that does not exist. */
    private static final String RECALCULATION_NOT_FOUND = "The grading recalculation does not exist";

    /** Persistence of the grade adjustments and the locks of the attempts. */
    private final AttemptGradeAdjustmentService adjustments;

    /** Lock of an attempt, taken by a keep choice that appends nothing. */
    private final AttemptGradeAdjustmentRepository adjustmentRepository;

    /** Challenge rows, to check the owner. */
    private final PracticalChallengeJpaRepository challenges;

    /** Plan versions of the challenge rows. */
    private final GradingPlanVersionJpaRepository versions;

    /** Active plan of each challenge row. */
    private final GradingPlanSelectionJpaRepository selections;

    /** Original plan of each attempt. */
    private final GradingPlanAttemptPinJpaRepository pins;

    /** LLM grading versions of the plan items. */
    private final GradingPlanLlmProjectionJpaRepository projections;

    /** Original run of each attempt. */
    private final GradingPlanRunJpaRepository runs;

    /** Accepted item results of the original runs. */
    private final GradingPlanRunItemJpaRepository runItems;
    /** Correction of the delivery of each run, which records whether the type's mandatory condition held. */
    private final EngineCorrectionJpaRepository corrections;

    /** Headers of the recalculations. */
    private final GradingRecalculationJpaRepository headers;

    /** Outcomes of the attempts of a recalculation. */
    private final GradingRecalculationItemJpaRepository items;

    /** Runs each attempt in its own transaction, started apart from the caller. */
    private final TransactionTemplate attemptTransactions;

    /** Time source for the instants of the recalculation. */
    private final Clock clock;

    /** Course-cohort access rule: view to preview and read, edit to recalculate and resolve. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Pure arithmetic of the grade. */
    private final GradingPlanCalculator calculator = new GradingPlanCalculator();

    /**
     * Creates the service.
     * @param adjustmentService grade adjustments, which append the revisions
     * @param lockRepository lock of an attempt
     * @param challengeRepository challenge rows
     * @param versionRepository plan versions
     * @param selectionRepository active plans
     * @param pinRepository original plans of the attempts
     * @param projectionRepository LLM grading versions of the plan items
     * @param runRepository original runs
     * @param runItemRepository accepted item results
     * @param correctionRepository corrections of the deliveries, which record the type gate
     * @param headerRepository recalculation headers
     * @param itemRepository recalculation outcomes
     * @param transactionManager transactions of the attempts
     * @param timeSource time source
     * @param accessPolicy course-cohort access rule of the challenge rows
     */
    public GradingRecalculationService(AttemptGradeAdjustmentService adjustmentService,
            AttemptGradeAdjustmentRepository lockRepository, PracticalChallengeJpaRepository challengeRepository,
            GradingPlanVersionJpaRepository versionRepository, GradingPlanSelectionJpaRepository selectionRepository,
            GradingPlanAttemptPinJpaRepository pinRepository, GradingPlanLlmProjectionJpaRepository projectionRepository,
            GradingPlanRunJpaRepository runRepository, GradingPlanRunItemJpaRepository runItemRepository,
            EngineCorrectionJpaRepository correctionRepository, GradingRecalculationJpaRepository headerRepository,
            GradingRecalculationItemJpaRepository itemRepository, PlatformTransactionManager transactionManager,
            Clock timeSource, ChallengeAccessPolicy accessPolicy) {
        this.challengeAccess = accessPolicy;
        this.adjustments = adjustmentService;
        this.adjustmentRepository = lockRepository;
        this.challenges = challengeRepository;
        this.versions = versionRepository;
        this.selections = selectionRepository;
        this.pins = pinRepository;
        this.projections = projectionRepository;
        this.runs = runRepository;
        this.runItems = runItemRepository;
        this.corrections = correctionRepository;
        this.headers = headerRepository;
        this.items = itemRepository;
        this.clock = timeSource;
        this.attemptTransactions = new TransactionTemplate(transactionManager);
        this.attemptTransactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Shows how many attempts a recalculation with the version would change, and why it would be refused.
     * @param challengeId the challenge row
     * @param planVersionId the plan version to recalculate with
     * @param professorId the caller, who must be allowed to view the challenge row
     * @return the affected attempts and the problems grouped by the version each one was graded with
     * @throws PracticalChallengeNotFoundException if the caller cannot see the challenge row
     * @throws GradingRecalculationRejectedException if the version is not the active version of the row
     */
    @Transactional(readOnly = true)
    public Preview preview(String challengeId, UUID planVersionId, String professorId) {
        viewed(challengeId, professorId);
        Plan plan = plan(challengeId, planVersionId);
        return new Preview(challengeId, planVersionId, plan.affected().size(), plan.pinned());
    }

    /**
     * Recalculates every published AUTOMATIC attempt of the row with the plan version and records each outcome.
     * Refused as a whole when any problem exists, so nothing changes in that case.
     * @param challengeId the challenge row
     * @param planVersionId the plan version to recalculate with
     * @param reason why the grades are recalculated, required
     * @param professorId the caller, who must be allowed to edit the challenge row
     * @return the completed header and its outcomes
     * @throws GradingRecalculationRejectedException if the reason is blank, the version is not active or it is incompatible
     */
    public Recalculation recalculate(String challengeId, UUID planVersionId, String reason, String professorId) {
        String text = requireReason(reason);
        edited(challengeId, professorId);
        Plan plan = plan(challengeId, planVersionId);
        if (!plan.compatible()) {
            throw new GradingRecalculationRejectedException(INCOMPATIBLE, plan.problems());
        }
        UUID recalculationId = UUID.randomUUID();
        headers.save(new GradingRecalculationEntity(recalculationId, challengeId, planVersionId, professorId, text,
                plan.affected().size(), clock.instant()));
        Context context = new Context(recalculationId, text, professorId, plan.target());
        List<GradingRecalculationItemEntity> outcomes = plan.affected().stream()
                .map(pin -> attemptTransactions.execute(status -> process(pin.getAttemptId(), context)))
                .toList();
        return attemptTransactions.execute(status -> complete(recalculationId, outcomes));
    }

    /**
     * Reads a recalculation and its outcomes, for the owner of its challenge row only.
     * @param recalculationId the recalculation
     * @param professorId the caller, who must be allowed to view the challenge row
     * @return the header and the outcomes in attempt order
     * @throws GradingRecalculationNotFoundException if the recalculation does not exist
     * @throws PracticalChallengeNotFoundException if the caller cannot see the challenge row
     */
    @Transactional(readOnly = true)
    public Recalculation find(UUID recalculationId, String professorId) {
        var header = headers.findById(recalculationId)
                .orElseThrow(() -> challengeAccess.missingResource(
                        new GradingRecalculationNotFoundException(RECALCULATION_NOT_FOUND)));
        viewed(header.getChallengeId(), professorId);
        return new Recalculation(header, items.findByKeyRecalculationIdOrderByKeyAttemptId(recalculationId));
    }

    /**
     * Decides a conflict. {@link #KEEP_MANUAL} keeps the manual grade and appends nothing, because a revision with the
     * same grade would only queue a no-op event for the Motor. {@link #TAKE_RECALCULATED} appends the recalculated grade
     * as a new revision, unless it equals the current grade. Neither option edits an existing revision.
     * @param recalculationId the recalculation
     * @param attemptId the conflicting attempt
     * @param resolution {@link #KEEP_MANUAL} or {@link #TAKE_RECALCULATED}
     * @param professorId the caller, who must be allowed to edit the challenge row
     * @return the resolved outcome
     * @throws GradingRecalculationNotFoundException if the recalculation or the attempt outcome does not exist
     * @throws GradingRecalculationConflictException if the outcome is not a conflict
     */
    @Transactional
    public GradingRecalculationItemEntity resolve(UUID recalculationId, String attemptId, String resolution,
            String professorId) {
        var header = headers.findById(recalculationId)
                .orElseThrow(() -> challengeAccess.missingResource(
                        new GradingRecalculationNotFoundException(RECALCULATION_NOT_FOUND)));
        edited(header.getChallengeId(), professorId);
        var item = items.findById(new GradingRecalculationItemKey(recalculationId, attemptId))
                .orElseThrow(() -> challengeAccess.missingResource(
                        new GradingRecalculationNotFoundException(NOT_IN_RECALCULATION)));
        if (!GradingRecalculationItemEntity.CONFLICT.equals(item.getStatus())) {
            throw new GradingRecalculationConflictException("Only a conflict can be resolved");
        }
        Instant now = clock.instant();
        if (KEEP_MANUAL.equals(resolution)) {
            adjustmentRepository.lockAttempt(attemptId);
        } else {
            Base base = adjustments.beginRevision(attemptId);
            Integer currentRevision = base.latest().map(GradeAdjustment::gradeRevision).orElse(0);
            if (!Objects.equals(currentRevision, item.getBaseRevision())) {
                throw new GradingRecalculationConflictException(
                        PracticalErrorCode.PRACTICAL_GRADING_RECALCULATION_ITEM_STALE,
                        "The attempt grade changed after the recalculation; recalculate again");
            }
            takeRecalculated(header, attemptId, professorId, base);
        }
        item.resolve(resolution, professorId, now);
        return item;
    }

    private void takeRecalculated(GradingRecalculationEntity header, String attemptId, String professorId, Base base) {
        BigDecimal next = recalculated(attemptId, policy(header.getPlanVersionId())).orElseThrow(
                () -> new GradingRecalculationConflictException("The attempt can no longer be recalculated"));
        if (next.compareTo(base.previous()) != 0) {
            adjustments.appendRevision(attemptId, professorId, base,
                    new Revision(next, header.getReason(), null, GradeAdjustmentOrigin.RECALCULATION, header.getId(),
                            false));
        }
    }

    /**
     * Processes one attempt in its own transaction, under the attempt lock, and records its outcome.
     * @param attemptId the attempt
     * @param context the recalculation being run
     * @return the recorded outcome
     */
    private GradingRecalculationItemEntity process(String attemptId, Context context) {
        Base base;
        try {
            base = adjustments.beginRevision(attemptId);
        } catch (GradeAdjustmentConflictException conflict) {
            return recordOutcome(context, attemptId, GradingRecalculationItemEntity.SKIPPED, SKIP_BASE_UNAVAILABLE, null,
                    null, null);
        }
        Integer baseRevision = base.latest().map(GradeAdjustment::gradeRevision).orElse(0);
        Optional<BigDecimal> next = recalculated(attemptId, context.target());
        if (base.latest().filter(adjustment -> adjustment.origin() == GradeAdjustmentOrigin.MANUAL).isPresent()) {
            return recordOutcome(context, attemptId, GradingRecalculationItemEntity.CONFLICT, null, baseRevision,
                    base.previous(), next.orElse(null));
        }
        if (next.isEmpty()) {
            String reason = runs.findByAttemptId(attemptId).isEmpty() ? SKIP_NO_ORIGINAL_RUN : SKIP_NOT_CALCULABLE;
            return recordOutcome(context, attemptId, GradingRecalculationItemEntity.SKIPPED, reason, baseRevision,
                    base.previous(), null);
        }
        if (next.get().compareTo(base.previous()) == 0) {
            return recordOutcome(context, attemptId, GradingRecalculationItemEntity.UNCHANGED, null, baseRevision,
                    base.previous(), next.get());
        }
        adjustments.appendRevision(attemptId, context.professorId(), base,
                new Revision(next.get(), context.reason(), null, GradeAdjustmentOrigin.RECALCULATION,
                        context.recalculationId(), false));
        return recordOutcome(context, attemptId, GradingRecalculationItemEntity.APPLIED, null, baseRevision,
                base.previous(), next.get());
    }

    private GradingRecalculationItemEntity recordOutcome(Context context, String attemptId, String outcome, String skip,
            Integer baseRevision, BigDecimal previous, BigDecimal next) {
        return items.save(new GradingRecalculationItemEntity(
                new GradingRecalculationItemKey(context.recalculationId(), attemptId), outcome, skip, baseRevision,
                previous, next));
    }

    private Recalculation complete(UUID recalculationId, List<GradingRecalculationItemEntity> outcomes) {
        var header = headers.findById(recalculationId)
                .orElseThrow(() -> new GradingRecalculationNotFoundException(RECALCULATION_NOT_FOUND));
        header.complete(count(outcomes, GradingRecalculationItemEntity.APPLIED),
                count(outcomes, GradingRecalculationItemEntity.UNCHANGED),
                count(outcomes, GradingRecalculationItemEntity.CONFLICT),
                count(outcomes, GradingRecalculationItemEntity.SKIPPED), clock.instant());
        log.info("GRADING_RECALCULATION_COMPLETED id={} challengeId={} affected={}", recalculationId,
                header.getChallengeId(), header.getAffectedCount());
        return new Recalculation(header, items.findByKeyRecalculationIdOrderByKeyAttemptId(recalculationId));
    }

    private static int count(List<GradingRecalculationItemEntity> outcomes, String status) {
        return (int) outcomes.stream().filter(outcome -> status.equals(outcome.getStatus())).count();
    }

    /**
     * Reads the new grade of an attempt from its original run, using only the items of the target version.
     * @param attemptId the attempt
     * @param target the target policy
     * @return the recalculated grade, or empty when there is no run or its results do not resolve to a grade
     */
    private Optional<BigDecimal> recalculated(String attemptId, GradingPlan target) {
        return runs.findByAttemptId(attemptId).flatMap(run -> {
            Set<String> targetItems = target.items().stream().map(GradingPlan.Item::itemId)
                    .collect(Collectors.toSet());
            var results = runItems.findAllByRunIdOrderByItemId(run.getId()).stream()
                    .map(GradingPlanRunItemEntity::result)
                    .filter(result -> targetItems.contains(result.itemId()))
                    .toList();
            Boolean typeGate = corrections.findByExecutionId(run.getExecutionId())
                    .map(EngineCorrectionEntity::getTypeGateMet).orElse(null);
            return calculator.calculate(target, results)
                    .map(grade -> GradingPlanTypeGate.apply(grade, typeGate).effective().automaticGrade());
        });
    }

    private Plan plan(String challengeId, UUID planVersionId) {
        var target = versions.findById(planVersionId).filter(version -> challengeId.equals(version.getChallengeId()))
                .orElseThrow(() -> new GradingRecalculationRejectedException(NOT_OWN_VERSION, List.of()));
        boolean active = selections.findById(challengeId).map(GradingPlanSelectionEntity::getActiveVersionId)
                .filter(planVersionId::equals).isPresent();
        if (!active) {
            throw new GradingRecalculationRejectedException(NOT_ACTIVE_VERSION, List.of());
        }
        Snapshot targetSnapshot = snapshot(target);
        List<GradingPlanAttemptPinEntity> affected = pins.findRecalculable(challengeId);
        Map<UUID, Long> perVersion = affected.stream().collect(Collectors.groupingBy(
                GradingPlanAttemptPinEntity::getPlanVersionId, TreeMap::new, Collectors.counting()));
        List<PinnedVersion> pinned = perVersion.entrySet().stream().map(entry -> new PinnedVersion(entry.getKey(),
                entry.getValue().intValue(), problems(entry.getKey(), targetSnapshot))).toList();
        return new Plan(affected, targetSnapshot.document().policy(), pinned);
    }

    private List<Problem> problems(UUID originalVersionId, Snapshot target) {
        var original = versions.findById(originalVersionId).orElseThrow(
                () -> new IllegalStateException("The original grading plan version is unavailable"));
        return GradingRecalculationCompatibility.check(snapshot(original), target);
    }

    private Snapshot snapshot(GradingPlanVersionEntity version) {
        Map<String, UUID> llm = projections.findByPlanVersionIdOrderByItemId(version.getId()).stream()
                .collect(Collectors.toMap(GradingPlanLlmProjectionEntity::getItemId,
                        GradingPlanLlmProjectionEntity::getLlmGradingVersionId));
        return new Snapshot(JSON.readValue(version.getDocumentContent(), GradingPlanDocument.class),
                version.getAdapterPolicyVersion(), llm);
    }

    private GradingPlan policy(UUID planVersionId) {
        var version = versions.findById(planVersionId).orElseThrow(
                () -> new IllegalStateException("The grading recalculation plan version is unavailable"));
        return snapshot(version).document().policy();
    }

    private void viewed(String challengeId, String professorId) {
        challengeAccess.requireView(challengeOf(challengeId), professorId);
    }

    private void edited(String challengeId, String professorId) {
        challengeAccess.requireEdit(challengeOf(challengeId), professorId);
    }

    private PracticalChallengeEntity challengeOf(String challengeId) {
        return challenges.findByIdWithType(challengeId)
                .orElseThrow(() -> challengeAccess.missingResource(new PracticalChallengeNotFoundException(challengeId)));
    }

    private static String requireReason(String reason) {
        if (reason == null || reason.isBlank() || reason.strip().length() > REASON_MAX_LENGTH) {
            throw new GradingRecalculationRejectedException(REASON_REQUIRED, List.of());
        }
        return reason.strip();
    }

    /**
     * The plan of a recalculation, checked before any attempt changes.
     *
     * @param affected the pins of the attempts to recalculate
     * @param target the target policy
     * @param pinned the attempts and the problems grouped by the version they were graded with
     */
    private record Plan(List<GradingPlanAttemptPinEntity> affected, GradingPlan target, List<PinnedVersion> pinned) {

        /**
         * Tells whether no version of the attempts has a problem.
         * @return true when the recalculation may run
         */
        boolean compatible() {
            return problems().isEmpty();
        }

        /**
         * Lists every problem, across the versions.
         * @return the problems
         */
        List<Problem> problems() {
            return pinned.stream().flatMap(version -> version.problems().stream()).toList();
        }
    }

    /**
     * The context shared by the attempts of one recalculation.
     *
     * @param recalculationId the recalculation
     * @param reason the reason written on each revision
     * @param professorId the caller who started it
     * @param target the target policy the attempts are recalculated with
     */
    private record Context(UUID recalculationId, String reason, String professorId, GradingPlan target) {
    }

    /**
     * What a preview answers: the affected attempts and the problems grouped by original version.
     *
     * @param challengeId the challenge row
     * @param planVersionId the plan version previewed
     * @param affectedCount the attempts a recalculation would process
     * @param pinnedVersions the attempts and the problems grouped by the version they were graded with
     */
    public record Preview(String challengeId, UUID planVersionId, int affectedCount,
            List<PinnedVersion> pinnedVersions) {

        /**
         * Tells whether the version can recalculate every affected attempt.
         * @return true when no version has a problem
         */
        public boolean compatible() {
            return pinnedVersions.stream().allMatch(version -> version.problems().isEmpty());
        }
    }

    /**
     * The attempts graded with one original version, and why that version cannot be recalculated, if it cannot.
     *
     * @param planVersionId the original version
     * @param attemptCount the affected attempts graded with it
     * @param problems the incompatibilities, empty when compatible
     */
    public record PinnedVersion(UUID planVersionId, int attemptCount, List<Problem> problems) {
    }

    /**
     * A recalculation and its outcomes.
     *
     * @param header the header
     * @param outcomes the outcome of each attempt, in attempt order
     */
    public record Recalculation(GradingRecalculationEntity header, List<GradingRecalculationItemEntity> outcomes) {
    }
}
