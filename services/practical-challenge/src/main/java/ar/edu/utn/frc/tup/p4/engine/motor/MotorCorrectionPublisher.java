package ar.edu.utn.frc.tup.p4.engine.motor;

import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.CalculatedGrade;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator.WeightedItem;
import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.events.kafka.CorrectedCriterion;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * The way out to Motor: decides <em>whether</em> a correction is announced
 * and hands the fact to the shared {@link EventPublisher}, which does the
 * rest (envelope, topic, key and storage in the caller's transaction).
 * Delivery retries survive broker failures and process restarts.
 * It announces only a final status ({@code COMPLETED},
 * {@code NO_COMPILE} or {@code ERROR}), never while the correction is
 * {@code PARTIAL}, so Motor does not close a course over pending work. In local
 * mode there is no producer template, so the event remains pending. It is called
 * from the two places that finalize a correction (the result processor and
 * the sweeper), inside their transaction: of two racing finalizations only
 * the one that commits announces anything. The first announcement that carries a grade
 * ({@code COMPLETED} with its quality, or {@code NO_COMPILE} as 0.00) is kept in the
 * {@link PublishedGradeStore} with the global plan minimum fact it carried: it is the grade Motor
 * closes the attempt with, so it is the base of the first grade adjustment, and the fact decides
 * whether an adjustment may waive the minimums.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class MotorCorrectionPublisher {

    /** Grade Motor closes a {@code NO_COMPILE} correction with. */
    private static final BigDecimal NO_COMPILE_GRADE = new BigDecimal("0.00");

    /**
     * Shared publisher of the platform bus.
     */
    private final EventPublisher eventPublisher;

    /** Ordered durable transport when the AI rollout is enabled. */
    private final ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore motorDelivery;

    /** First graded announcement of each attempt, the base of its grade adjustments. */
    private final PublishedGradeStore publishedGrades;

    /**
     * Announces the correction of an attempt to Motor if its status is final.
     * @param attemptId the attempt the correction belongs to
     * @param status the status the correction reached
     * @param quality the overall quality, or {@code null} if there is none
     * @param correctionId the correction that reached this status, so Motor can read exactly that one
     */
    public void publish(String attemptId, EngineCorrectionStatus status, BigDecimal quality, UUID correctionId) {
        publish(attemptId, status, quality, correctionId, null);
    }

    /**
     * Announces the correction with the per-criterion breakdown of an LLM rubric grade, so Motor
     * recalculates the quality from it. The breakdown only travels with {@code COMPLETED}, and an
     * empty one travels as {@code null}: an empty array never means "no rubric".
     * @param attemptId the attempt the correction belongs to
     * @param status the status the correction reached
     * @param quality the overall quality, or {@code null} if there is none
     * @param correctionId the correction that reached this status, so Motor can read exactly that one
     * @param criteria the pinned rubric criteria with their scores, or {@code null} when there is no breakdown
     */
    public void publish(String attemptId, EngineCorrectionStatus status, BigDecimal quality, UUID correctionId,
            List<CorrectedCriterion> criteria) {
        publishLegacy(attemptId, status, quality, correctionId, criteria, null);
    }

    /**
     * Announces a standalone grade whose mandatory condition of the challenge type failed. The grade and the criteria
     * are already zero, and the veto travels in the same minimum-verdict fact a plan uses
     * ({@code required_minimums_met = false}), so it is stored with the original announcement and survives a later
     * grade-only rectification.
     * @param attemptId the attempt the correction belongs to
     * @param status the status the correction reached
     * @param quality the effective (zero) grade
     * @param correctionId the correction that reached this status
     * @param criteria the pinned rubric criteria, all scored zero
     */
    public void publishVetoed(String attemptId, EngineCorrectionStatus status, BigDecimal quality, UUID correctionId,
            List<CorrectedCriterion> criteria) {
        publishLegacy(attemptId, status, quality, correctionId, criteria, Boolean.FALSE);
    }

    private void publishLegacy(String attemptId, EngineCorrectionStatus status, BigDecimal quality, UUID correctionId,
            List<CorrectedCriterion> criteria, Boolean requiredMinimumsMet) {
        if (status == null || status == EngineCorrectionStatus.PARTIAL) {
            return;
        }
        if (publishedGrades.planPinned(attemptId)) {
            log.debug("Plan attempt {} cannot announce a legacy component", attemptId);
            return;
        }
        announce(attemptId, status, quality, correctionId, criteria, requiredMinimumsMet);
    }

    /**
     * Uses the existing durable transport only for an actual registered global publication.
     * Caller must have verified the explicit external Motor compatibility gate.
     * @param attemptId owning attempt
     * @param correctionId stable global publication identity
     * @param grade complete original result, including all global criteria and minimum facts
     */
    public void publishPlan(String attemptId, UUID correctionId, CalculatedGrade grade) {
        publishPlan(attemptId, correctionId, grade, false);
    }

    /**
     * Announces the global grade of a plan, vetoing approval when the mandatory condition of the challenge type
     * failed. The grade and the criteria of an effective failed-gate result are already zero, so Motor's own
     * recalculation still equals the published grade; the veto travels in the existing minimum-verdict fact.
     * @param attemptId original attempt
     * @param correctionId stable global correction identity
     * @param grade the effective result, already adjusted for the gate
     * @param typeGateFailed whether the mandatory condition of the challenge type failed
     */
    public void publishPlan(String attemptId, UUID correctionId, CalculatedGrade grade, boolean typeGateFailed) {
        if (!publishedGrades.planPinned(attemptId)
                || !publishedGrades.globalPlanRegistered(attemptId, correctionId, grade.automaticGrade())) {
            throw new IllegalStateException("A global plan publication must be registered before announcing its grade");
        }
        announce(attemptId, EngineCorrectionStatus.COMPLETED, grade.automaticGrade(), correctionId,
                planCriteria(grade),
                grade.failedMinimumItemIds().isEmpty() && !typeGateFailed);
    }

    /**
     * Whether the grade of a global plan can be announced consistently, so the caller can decide before
     * persisting anything.
     * @param grade complete original result
     * @return false when no weights make Motor's recalculation equal the published grade
     */
    public boolean canAnnouncePlan(CalculatedGrade grade) {
        try {
            planCriteria(grade);
            return true;
        } catch (IllegalStateException unreconcilable) {
            return false;
        }
    }

    /**
     * Motor recalculates the grade as the sum of {@code score * weight / 100} over the array, so a
     * criterion without a score cannot travel in it. A not-applicable criterion therefore leaves the
     * array and the applicable ones carry their redistributed weights. Those weights total exactly 100
     * <em>and</em> make Motor's recalculation round to the published grade (see
     * {@link AnnouncedPlanWeights}); scores are never changed. A plan without not-applicable criteria
     * keeps its original weights untouched.
     * @param grade complete original result
     * @return the applicable criteria in plan order
     */
    public static List<CorrectedCriterion> planCriteria(CalculatedGrade grade) {
        var applicable = grade.items().stream().filter(WeightedItem::applicable).toList();
        var weights = AnnouncedPlanWeights.of(applicable, grade.automaticGrade());
        return IntStream.range(0, applicable.size()).mapToObj(index -> {
            WeightedItem item = applicable.get(index);
            return new CorrectedCriterion(
                    item.item().itemId(),
                    item.label(),
                    weights.get(index),
                    item.score(),
                    item.item().source().name(),
                    item.description(),
                    item.feedback(),
                    item.scoringGuidance());
        }).toList();
    }

    /**
     * Announces the deterministic compilation closure of an original plan attempt.
     *
     * <p>No criterion was evaluated, so the payload carries the existing compilation status
     * without a grade and without the plan minimum fact: the key is omitted instead of claiming
     * that the minima were met or failed. The first announcement of an attempt is never repeated.
     * @param attemptId owning attempt
     * @param correctionId exact exposed compilation correction, resolvable by the Motor
     * @return true when this call announced the closure, false when the attempt already had one
     */
    public boolean publishPlanCompilationFailure(String attemptId, UUID correctionId) {
        if (!publishedGrades.planPinned(attemptId)) {
            throw new IllegalStateException("A plan compilation closure requires an original plan pin");
        }
        if (publishedGrades.announced(attemptId)) {
            return false;
        }
        announce(attemptId, EngineCorrectionStatus.NO_COMPILE, null, correctionId, null, null);
        return true;
    }

    /**
     * Single place where the payload is built, so the legacy paths, the per-criterion breakdown and
     * the original plan fact always travel through the same final-status filter.
     * @param attemptId the attempt the correction belongs to
     * @param status the status the correction reached
     * @param quality the overall quality, or {@code null} if there is none
     * @param correctionId the correction that reached this status
     * @param criteria the pinned rubric breakdown, or {@code null} when the correction has none
     * @param requiredMinimumsMet the original plan fact, or {@code null} when there is no plan
     */
    private void announce(String attemptId, EngineCorrectionStatus status, BigDecimal quality, UUID correctionId,
            List<CorrectedCriterion> criteria, Boolean requiredMinimumsMet) {
        if (status == null || status == EngineCorrectionStatus.PARTIAL) {
            log.debug("Attempt {} is {}: nothing is published to Motor yet", attemptId, status);
            return;
        }
        List<CorrectedCriterion> breakdown = status == EngineCorrectionStatus.COMPLETED && criteria != null
                && !criteria.isEmpty() ? criteria : null;
        ChallengeCorrectedPayload payload = new ChallengeCorrectedPayload(attemptId, quality, status.name(),
                correctionId, breakdown, requiredMinimumsMet);
        if (status != EngineCorrectionStatus.COMPLETED || !motorDelivery.correction(payload)) {
            eventPublisher.publishChallengeCorrected(payload);
        }
        if (status == EngineCorrectionStatus.NO_COMPILE) {
            publishedGrades.recordFirst(attemptId, status, NO_COMPILE_GRADE, correctionId, requiredMinimumsMet);
        } else if (status == EngineCorrectionStatus.COMPLETED && quality != null) {
            publishedGrades.recordFirst(attemptId, status, quality, correctionId, requiredMinimumsMet);
        }
    }
}
