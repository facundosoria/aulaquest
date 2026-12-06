package ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.CriterionGradeMath;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.DimensionGradeMath;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.GradeAdjustmentBaselineProvider.Baseline;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentCriterion;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionState;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.services.EvaluationProfileMapper;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Reconstructs the original dimension baseline from the exact announced {@link EngineCorrectionEntity},
 * its {@link CorrectionDimensionEntity} rows, and its frozen {@link EvaluationProfileEntity}.
 */
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class FrozenDimensionBaselineReader {

    /** Stored engine corrections. */
    private final EngineCorrectionJpaRepository corrections;

    /** Stored per-dimension scores for each correction. */
    private final CorrectionDimensionJpaRepository correctionDimensions;

    /** Frozen weights of the correction's evaluation profile. */
    private final ProfileDimensionWeightJpaRepository profileWeights;

    /** Mapper reconstructing {@link EvaluationProfile} from immutable profile rows. */
    private final EvaluationProfileMapper profileMapper;

    /**
     * Reads the frozen dimension baseline for the exact announced correction.
     *
     * @param attemptId owning attempt identifier
     * @param announcedCorrectionId exact announced correction identifier
     * @return frozen dimension baseline with profile, or empty when unavailable or incomplete
     */
    public Optional<Baseline> read(String attemptId, UUID announcedCorrectionId) {
        if (announcedCorrectionId == null) {
            return Optional.empty();
        }
        Optional<EngineCorrectionEntity> found = corrections.findByIdAndAttemptId(announcedCorrectionId, attemptId);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        EngineCorrectionEntity correction = found.orElseThrow();
        if (correction.isEvidenceOnly() || !isTerminalGradedStatus(correction.getStatus())) {
            return Optional.empty();
        }
        EvaluationProfileEntity profileEntity = correction.getEvaluationProfile();
        if (profileEntity == null) {
            return Optional.empty();
        }
        List<CorrectionDimensionEntity> dimensions = correctionDimensions.findAllByEngineCorrectionId(correction.getId());
        if (dimensions.isEmpty()) {
            return Optional.empty();
        }
        List<ProfileDimensionWeightEntity> weights = profileWeights.findAllByEvaluationProfileId(profileEntity.getId());
        if (weights.isEmpty()) {
            return Optional.empty();
        }

        EvaluationProfile profile = profileMapper.toProfile(profileEntity, weights);
        List<GradeAdjustmentCriterion> rows = new ArrayList<>(dimensions.size());
        for (CorrectionDimensionEntity row : dimensions) {
            Optional<GradeAdjustmentCriterion> mapped = mapDimensionRow(row, profile);
            if (mapped.isEmpty()) {
                return Optional.empty();
            }
            rows.add(mapped.orElseThrow());
        }

        CriterionGradeMath.Result calculated = DimensionGradeMath.calculate(rows, profile);
        return Optional.of(new Baseline(GradeAdjustmentKind.DIMENSION, calculated.criteria(), profile));
    }

    private static boolean isTerminalGradedStatus(EngineCorrectionStatus status) {
        return status == EngineCorrectionStatus.COMPLETED || status == EngineCorrectionStatus.NO_COMPILE;
    }

    private static Optional<GradeAdjustmentCriterion> mapDimensionRow(
            CorrectionDimensionEntity row,
            EvaluationProfile profile) {
        DimensionType type = parseDimensionType(row.getDimension());
        DimensionState state = parseDimensionState(row.getState());
        if (type == null || state == null) {
            return Optional.empty();
        }
        boolean notApplicable;
        BigDecimal score;
        if (state == DimensionState.NOT_APPLICABLE) {
            notApplicable = true;
            score = BigDecimal.ZERO;
        } else if (state == DimensionState.COMPLETED && row.getSubScore() != null) {
            notApplicable = false;
            score = BigDecimal.valueOf(row.getSubScore());
        } else {
            return Optional.empty();
        }

        String source = row.getSource() == null ? null : row.getSource().name();
        BigDecimal effectiveWeight = row.getWeight() == null ? BigDecimal.ZERO : BigDecimal.valueOf(row.getWeight());
        return Optional.of(new GradeAdjustmentCriterion(
                GradeAdjustmentKind.DIMENSION,
                type.name(),
                null,
                profile.weightOf(type),
                effectiveWeight,
                score,
                null,
                null,
                null,
                notApplicable,
                false,
                source,
                Boolean.FALSE));
    }

    private static DimensionType parseDimensionType(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return DimensionType.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }

    private static DimensionState parseDimensionState(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return DimensionState.valueOf(value);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
