package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.CriterionGradeMath;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.GradeAdjustmentBaselineProvider.Baseline;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews;
import ar.edu.utn.frc.tup.p4.engine.motor.AnnouncedPlanWeights;
import ar.edu.utn.frc.tup.p4.engine.motor.AnnouncedPlanWeights.WeightedScore;
import ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanTypeGate;
import ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity;
import ar.edu.utn.frc.tup.p4.repositories.GradingPlanPublicationJpaRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reconstructs the original announced criterion baseline from an immutable
 * {@link GradingPlanPublicationEntity}, applying {@link GradingPlanTypeGate} and
 * {@link AnnouncedPlanWeights} without consulting any active plan version.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class FrozenPlanBaselineReader {

    /** Total percentage represented by all weights. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Scale used for legacy effective-weight redistribution when {@code effective_weight} was null. */
    private static final int WEIGHT_SCALE = 12;

    /** Shared Jackson 3 mapper for frozen publication JSON. */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Immutable global plan publications. */
    private final GradingPlanPublicationJpaRepository publications;

    /**
     * Reads the frozen plan baseline for {@code attemptId} if a global plan publication exists
     * and matches {@code announcedCorrectionId} when provided.
     *
     * @param attemptId owning attempt identifier
     * @param announcedCorrectionId announced correction/run identifier, or {@code null}
     * @return frozen criterion baseline, or empty when the attempt has no matching plan publication
     */
    public Optional<Baseline> read(String attemptId, UUID announcedCorrectionId) {
        Optional<GradingPlanPublicationEntity> found = publications.findByAttemptId(attemptId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        GradingPlanPublicationEntity publication = found.orElseThrow();
        if (announcedCorrectionId != null && !publication.getId().equals(announcedCorrectionId)) {
            return Optional.empty();
        }
        GradingPlanViews.Result result = parseResult(publication.getResultContent());
        if (result == null || result.items() == null || result.items().isEmpty()) {
            return Optional.empty();
        }

        boolean gateFailed = Boolean.FALSE.equals(result.typeGateMet());
        BigDecimal effectiveGrade = GradingPlanTypeGate.effectiveGrade(
                result.automaticGrade(), result.typeGateMet());

        List<GradingPlanViews.ItemResult> items = result.items();
        BigDecimal applicableWeightSum = items.stream()
                .filter(item -> !item.notApplicable())
                .map(GradingPlanViews.ItemResult::weight)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<WeightedScore> applicableInputs = new ArrayList<>();
        for (GradingPlanViews.ItemResult item : items) {
            if (!item.notApplicable()) {
                BigDecimal rawEffectiveWeight = resolveRawEffectiveWeight(item, applicableWeightSum);
                BigDecimal effectiveScore = gateFailed ? BigDecimal.ZERO : item.score();
                applicableInputs.add(new WeightedScore(rawEffectiveWeight, effectiveScore));
            }
        }
        if (applicableInputs.isEmpty()) {
            return Optional.empty();
        }

        List<BigDecimal> announcedWeights = AnnouncedPlanWeights.resolveWeights(applicableInputs, effectiveGrade);
        List<GradeAdjustmentCriterion> rows = buildRows(items, announcedWeights, gateFailed);
        CriterionGradeMath.Result calculated = CriterionGradeMath.calculate(rows);
        return Optional.of(new Baseline(GradeAdjustmentKind.CRITERION, calculated.criteria(), null));
    }

    private static BigDecimal resolveRawEffectiveWeight(
            GradingPlanViews.ItemResult item,
            BigDecimal applicableWeightSum) {
        if (item.effectiveWeight() != null) {
            return item.effectiveWeight();
        }
        if (applicableWeightSum.compareTo(HUNDRED) == 0) {
            return item.weight();
        }
        return item.weight().multiply(HUNDRED).divide(applicableWeightSum, WEIGHT_SCALE, RoundingMode.HALF_UP);
    }

    private static List<GradeAdjustmentCriterion> buildRows(
            List<GradingPlanViews.ItemResult> items,
            List<BigDecimal> announcedWeights,
            boolean gateFailed) {
        List<GradeAdjustmentCriterion> rows = new ArrayList<>(items.size());
        int applicableIndex = 0;
        for (GradingPlanViews.ItemResult item : items) {
            boolean notApplicable = item.notApplicable();
            BigDecimal effectiveWeight;
            if (notApplicable) {
                effectiveWeight = BigDecimal.ZERO;
            } else {
                effectiveWeight = announcedWeights.get(applicableIndex);
                applicableIndex++;
            }
            BigDecimal score = notApplicable || gateFailed ? BigDecimal.ZERO : item.score();
            String source = item.source() == null ? null : item.source().name();
            rows.add(new GradeAdjustmentCriterion(
                    GradeAdjustmentKind.CRITERION,
                    item.itemId(),
                    item.label(),
                    item.weight(),
                    effectiveWeight,
                    score,
                    null,
                    item.minimum(),
                    null,
                    notApplicable,
                    false,
                    source,
                    null));
        }
        return rows;
    }

    private static GradingPlanViews.Result parseResult(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return JSON.readValue(json, GradingPlanViews.Result.class);
        } catch (JacksonException ex) {
            throw new IllegalStateException("Frozen grading plan result_content cannot be parsed", ex);
        }
    }
}
