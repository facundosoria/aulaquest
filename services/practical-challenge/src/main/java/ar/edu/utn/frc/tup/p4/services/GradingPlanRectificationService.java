package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.Revision;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument;
import ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeCommentValidator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanCalculator;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTypeGate;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackRevisionEntity;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmResultJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Corrects a grade that was published as provisional when the AI criterion that was missing from it answers.
 *
 * <p>It runs inside the transaction that accepts the late answer, so the accepted component, the revised grade
 * and the refreshed feedback commit together or not at all. It appends the next grade revision with the origin
 * {@code AI_COMPLETION}, which the Motor receives as a rectification. It only does so while the attempt has no
 * revision yet or its latest one is itself an {@code AI_COMPLETION}: a grade decided afterwards (manual, integrity
 * sanction, retest or recalculation) is never replaced, although the feedback text is still refreshed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
@SuppressWarnings("PMD.CommentSize")
public class GradingPlanRectificationService {

    /** Actor recorded for a revision that the platform appends on its own. */
    public static final String SYSTEM_ACTOR = "system:ai-completion";

    /** Reason recorded on the revision. */
    static final String REASON = "AI_COMPLETED";

    /** Closed internal codec. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Grade revisions, which queue the rectification for the Motor. */
    private final AttemptGradeAdjustmentService adjustments;
    /** Immutable plan content. */
    private final GradingPlanVersionJpaRepository versions;
    /** Correction of the delivery, which records the mandatory condition of the challenge type. */
    private final EngineCorrectionJpaRepository corrections;
    /** Shared ledger, whose rows tell which items are AI items. */
    private final LlmGradingInferenceJpaRepository inferences;
    /** Accepted private components. */
    private final GradingPlanLlmResultJpaRepository components;
    /** Published student-visible feedback. */
    private final LlmGradingFeedbackJpaRepository feedback;
    /** Optional bounded counters. */
    private final GradingAiMetrics metrics;
    /** Fresh state and INSERT-only revisions. */
    private final EntityManager em;
    /** Shared time source. */
    private final Clock clock;

    /**
     * Rectifies the published grade of a run after one of its pending AI items was accepted.
     * @param run locked published original run
     * @param rows every item of the run, with the accepted one already evaluated
     * @param acceptedOperation operation of the item that was just accepted
     * @return true when a new grade revision was appended
     */
    public boolean rectify(GradingPlanRunEntity run, List<GradingPlanRunItemEntity> rows,
            java.util.UUID acceptedOperation) {
        var document = JSON.readValue(versions.findById(run.getPlanVersionId()).orElseThrow().getDocumentContent(),
                GradingPlanDocument.class);
        var aiItems = document.items().stream()
                .filter(item -> item.source() == GradingPlan.Source.NON_DETERMINISTIC)
                .map(GradingPlanDocument.Item::itemId).collect(Collectors.toSet());
        // An AI item that waits for the teacher leaves the calculation like a pending one, so another AI item that
        // answers late still reaches the grade; any other unresolved item still refuses it.
        var results = rows.stream().map(row -> waitingForTheAi(row, aiItems) ? new GradingPlanItemResult(
                row.getItemId(), GradingPlanItemResult.State.AI_PENDING, null) : row.result()).toList();
        boolean stillPending = results.stream().anyMatch(value -> value.state() == GradingPlanItemResult.State.AI_PENDING);
        var calculator = new GradingPlanCalculator();
        var calculated = stillPending ? calculator.calculateProvisional(document.policy(), results)
                : calculator.calculate(document.policy(), results);
        if (calculated.isEmpty()) {
            return false;
        }
        Boolean typeGate = corrections.findByExecutionId(run.getExecutionId())
                .map(EngineCorrectionEntity::getTypeGateMet).orElse(null);
        var quality = GradingPlanTypeGate.apply(calculated.orElseThrow(), typeGate).effective().automaticGrade();
        refreshFeedback(run, acceptedOperation);
        var base = adjustments.beginRevision(run.getAttemptId());
        var decided = base.latest().map(value -> value.origin())
                .filter(origin -> origin != GradeAdjustmentOrigin.AI_COMPLETION);
        if (decided.isPresent()) {
            log.info("GRADING_PLAN_RECTIFICATION_SKIPPED runId={} origin={}", run.getId(), decided.orElseThrow());
            return false;
        }
        if (base.previous().compareTo(quality) == 0) {
            log.info("GRADING_PLAN_RECTIFICATION_UNCHANGED runId={}", run.getId());
            return false;
        }
        adjustments.appendRevision(run.getAttemptId(), SYSTEM_ACTOR, base,
                new Revision(quality, REASON, null, GradeAdjustmentOrigin.AI_COMPLETION, null, false));
        metrics.rectified();
        log.info("GRADING_PLAN_GRADE_RECTIFIED runId={}", run.getId());
        return true;
    }

    /**
     * Whether an item still waits for the AI: it is pending, or it sits in review and is an AI item, which is the
     * case when it has a ledger row with its own identity or its plan item is not deterministic.
     * @param row item of the run
     * @param aiItems plan items whose source is the AI
     * @return true when the item is left out of the grade like a pending one
     */
    private boolean waitingForTheAi(GradingPlanRunItemEntity row, java.util.Set<String> aiItems) {
        return switch (row.getState()) {
            case AI_PENDING -> true;
            case REVIEW_REQUIRED -> aiItems.contains(row.getItemId()) || inferences.existsById(row.getId());
            default -> false;
        };
    }

    /**
     * Replaces the sentence that stood in for the pending criterion with the accepted feedback, unless a teacher
     * already edited the published feedback.
     * @param run original run
     * @param operation operation of the item that was just accepted
     */
    private void refreshFeedback(GradingPlanRunEntity run, java.util.UUID operation) {
        var published = feedback.findByAttemptId(run.getAttemptId()).orElse(null);
        var accepted = components.findById(operation).orElse(null);
        if (published == null || accepted == null || published.isTeacherModified()
                || !run.getId().equals(published.getPlanRunId())) {
            return;
        }
        var current = JSON.readValue(published.getPublishedContent(), GradingFeedbackContent.class);
        var fresh = JSON.readValue(accepted.getFeedbackContent(), GradingFeedbackContent.class);
        var byId = fresh.criteria().stream().collect(Collectors.toMap(
                GradingFeedbackContent.CriterionFeedback::criterionId, value -> value, (first, second) -> first));
        List<GradingFeedbackContent.CriterionFeedback> criteria = new ArrayList<>();
        for (var criterion : current.criteria()) {
            criteria.add(byId.getOrDefault(criterion.criterionId(), criterion));
        }
        List<GradingFeedbackContent.Comment> comments = new ArrayList<>(current.comments());
        comments.addAll(fresh.comments());
        var merged = new GradingFeedbackContent(current.summary(), criteria,
                comments.stream().limit(GradingCodeCommentValidator.MAX_COMMENTS).toList(), current.language());
        published.refreshPublishedContent(JSON.writeValueAsString(merged));
        em.persist(new LlmGradingFeedbackRevisionEntity(published, null));
        log.info("GRADING_PLAN_FEEDBACK_REFRESHED runId={} at={}", run.getId(), clock.instant());
    }
}
