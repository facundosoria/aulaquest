package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.FrozenDimensionBaselineReader;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.FrozenLlmBaselineReader;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.FrozenPlanBaselineReader;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Resolves the frozen original criterion or dimension baseline of an attempt as announced to Motor,
 * without reading mutable active rubrics, teacher drafts, or subsequent adjustment revisions.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GradeAdjustmentBaselineProvider {

    /** Reader for global grading-plan publications. */
    private final FrozenPlanBaselineReader planReader;

    /** Reader for standalone LLM rubric publications. */
    private final FrozenLlmBaselineReader llmReader;

    /** Reader for engine correction dimension snapshots. */
    private final FrozenDimensionBaselineReader dimensionReader;

    /**
     * Resolves the frozen original baseline for {@code attemptId} and its announced correction.
     *
     * @param attemptId owning attempt identifier
     * @param announcedCorrectionId exact announced correction or plan run identifier, or {@code null}
     * @return immutable original baseline, or empty when no frozen criterion/dimension snapshot exists
     */
    @Transactional(readOnly = true)
    public Optional<Baseline> original(String attemptId, UUID announcedCorrectionId) {
        Objects.requireNonNull(attemptId, "attemptId is required");
        return planReader.read(attemptId, announcedCorrectionId)
                .or(() -> llmReader.read(attemptId))
                .or(() -> dimensionReader.read(attemptId, announcedCorrectionId));
    }

    /**
     * Frozen original baseline snapshot of an attempt.
     *
     * @param kind whether the baseline consists of rubric criteria or engine dimensions
     * @param criteria immutable list of original criteria or dimensions
     * @param profile frozen evaluation profile for {@code DIMENSION} baselines; {@code null} for {@code CRITERION}
     */
    public record Baseline(
            GradeAdjustmentKind kind,
            List<GradeAdjustmentCriterion> criteria,
            EvaluationProfile profile) {

        /** Enforces an immutable criteria list. */
        public Baseline {
            criteria = List.copyOf(criteria);
        }
    }
}
