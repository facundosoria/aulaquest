package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.CriterionGradeMath;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.GradeAdjustmentBaselineProvider.Baseline;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingInferenceEntity;
import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.services.LlmGradingFeedbackService.CriterionPoints;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Reconstructs the original criterion baseline for standalone LLM-graded attempts from the
 * immutable {@code llm_grading_feedback.grade_details} snapshot and the rubric version pinned
 * to the attempt or inference (never teacher drafts or the challenge's current rubric).
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class FrozenLlmBaselineReader {

    /** Type reference for parsing immutable {@code grade_details} JSON. */
    private static final TypeReference<List<CriterionPoints>> CRITERION_POINTS_LIST = new TypeReference<>() {
    };

    /** Shared Jackson 3 mapper for frozen LLM snapshots. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Published LLM feedback holding immutable {@code grade_details}. */
    private final LlmGradingFeedbackJpaRepository feedbacks;

    /** Attempts carrying the durable pinned {@code llm_grading_version_id}. */
    private final AttemptJpaRepository attempts;

    /** Immutable pinned LLM rubric versions. */
    private final LlmGradingVersionJpaRepository rubricVersions;

    /** Inferences carrying {@code llm_grading_version_id} when not pinned on the attempt. */
    private final LlmGradingInferenceJpaRepository inferences;

    /**
     * Reads the frozen standalone LLM criterion baseline for {@code attemptId}.
     *
     * @param attemptId owning attempt identifier
     * @return frozen criterion baseline, or empty when no standalone LLM grade details exist
     */
    public Optional<Baseline> read(String attemptId) {
        Optional<LlmGradingFeedbackEntity> found = feedbacks.findByAttemptId(attemptId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        LlmGradingFeedbackEntity feedback = found.orElseThrow();
        if (feedback.getPlanRunId() != null) {
            return Optional.empty();
        }
        List<CriterionPoints> points = parseGradeDetails(feedback.getGradeDetails());
        if (points == null || points.isEmpty()) {
            return Optional.empty();
        }

        Map<String, String> labelsById = pinnedLabels(attemptId, feedback.getId());
        List<GradeAdjustmentCriterion> rows = new ArrayList<>(points.size());
        for (CriterionPoints point : points) {
            BigDecimal weight = point.originalWeight() != null ? point.originalWeight() : point.weight();
            rows.add(new GradeAdjustmentCriterion(
                    GradeAdjustmentKind.CRITERION,
                    point.criterionId(),
                    labelsById.get(point.criterionId()),
                    weight,
                    point.weight(),
                    point.score(),
                    null,
                    null,
                    null,
                    false,
                    false,
                    GradingPlan.Source.NON_DETERMINISTIC.name(),
                    null));
        }

        CriterionGradeMath.Result calculated = CriterionGradeMath.calculate(rows);
        return Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, calculated.criteria(), null));
    }

    private Map<String, String> pinnedLabels(String attemptId, UUID feedbackId) {
        UUID pinnedVersionId = attempts.findById(attemptId)
                .map(AttemptEntity::getLlmGradingVersionId)
                .orElse(null);
        if (pinnedVersionId == null) {
            pinnedVersionId = inferences.findById(feedbackId)
                    .map(LlmGradingInferenceEntity::getLlmGradingVersionId)
                    .orElse(null);
        }
        if (pinnedVersionId == null) {
            return Map.of();
        }
        return rubricVersions.findById(pinnedVersionId)
                .map(LlmGradingVersionEntity::getRubricContent)
                .map(FrozenLlmBaselineReader::parseRubricLabels)
                .orElse(Map.of());
    }

    private static List<CriterionPoints> parseGradeDetails(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return JSON.readValue(json, CRITERION_POINTS_LIST);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Frozen llm_grading_feedback.grade_details cannot be parsed", ex);
        }
    }

    private static Map<String, String> parseRubricLabels(String rubricJson) {
        if (rubricJson == null || rubricJson.isBlank()) {
            return Map.of();
        }
        try {
            GradingRubric rubric = JSON.readValue(rubricJson, GradingRubric.class);
            if (rubric == null || rubric.criteria() == null) {
                return Map.of();
            }
            return rubric.criteria().stream()
                    .filter(criterion -> criterion.label() != null)
                    .collect(Collectors.toMap(
                            GradingRubric.Criterion::id,
                            GradingRubric.Criterion::label,
                            (first, second) -> first));
        } catch (JacksonException ex) {
            throw new IllegalStateException("Pinned llm_grading_version rubric_content cannot be parsed", ex);
        }
    }
}
