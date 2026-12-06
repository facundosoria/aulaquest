package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CorrectionRubricResponse;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Rebuilds the rubric a correction was scored with from the immutable profile
 * linked to it. It never invents a value: whatever the stored rows do not
 * allow to rebuild comes out null, and a correction without a profile has no
 * rubric at all.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CorrectionRubricMapper {

    /**
     * Mode of a published preset.
     */
    private static final String MODE_PRESET = "preset";

    /**
     * Mode of a rubric customized for one challenge.
     */
    private static final String MODE_CUSTOM = "custom";

    /**
     * Stored profiles, to reach the preset a custom rubric is based on.
     */
    private final EvaluationProfileJpaRepository profileRepository;

    /**
     * Stored weights of each profile.
     */
    private final ProfileDimensionWeightJpaRepository weightRepository;

    /**
     * Describes the rubric of a correction.
     * @param correction the stored correction
     * @return the rubric, or empty if the correction has no linked profile
     */
    public Optional<CorrectionRubricResponse> map(EngineCorrectionEntity correction) {
        EvaluationProfileEntity profile = correction.getEvaluationProfile();
        if (profile == null) {
            return Optional.empty();
        }
        boolean preset = profile.getOwnerChallengeId() == null && profile.getOwnerProfessorId() == null;
        Optional<EvaluationProfileEntity> base = preset ? Optional.of(profile) : base(profile);
        return Optional.of(new CorrectionRubricResponse(
                preset ? MODE_PRESET : MODE_CUSTOM,
                base.map(EvaluationProfileEntity::getName).orElse(null),
                base.map(EvaluationProfileEntity::getVersion).orElse(null),
                profile.getName(),
                profile.getVersion(),
                profile.getCorrectnessThreshold(),
                weights(profile).orElse(null),
                styleChecks(profile).orElse(null)));
    }

    private Optional<EvaluationProfileEntity> base(EvaluationProfileEntity profile) {
        return Optional.ofNullable(profile.getBaseProfileId()).flatMap(profileRepository::findById);
    }

    /**
     * The four weights, or empty if any of them is not stored: a missing row is
     * not a zero weight.
     * @param profile the stored profile
     * @return the weights, or empty if they cannot be rebuilt
     */
    private Optional<EvaluationRubricResponse.Weights> weights(EvaluationProfileEntity profile) {
        Map<DimensionType, Integer> stored = new EnumMap<>(DimensionType.class);
        for (ProfileDimensionWeightEntity row : weightRepository.findAllByEvaluationProfileId(profile.getId())) {
            try {
                stored.put(DimensionType.valueOf(row.getDimension()), row.getWeight());
            } catch (IllegalArgumentException unknown) {
                log.warn("Profile {} has a weight for the unknown dimension '{}': ignored", profile.getId(),
                        row.getDimension());
            }
        }
        if (!stored.keySet().containsAll(List.of(DimensionType.CORRECTNESS, DimensionType.PERFORMANCE,
                DimensionType.COMPLEXITY, DimensionType.STYLE))) {
            return Optional.empty();
        }
        return Optional.of(new EvaluationRubricResponse.Weights(stored.get(DimensionType.CORRECTNESS),
                stored.get(DimensionType.PERFORMANCE), stored.get(DimensionType.COMPLEXITY),
                stored.get(DimensionType.STYLE),
                stored.get(DimensionType.CUSTOM_CRITERIA)));
    }

    /**
     * The ids of the stored criteria in catalog order, or empty if the stored
     * value holds an id the catalog does not know.
     * @param profile the stored profile
     * @return the ids, or empty if they cannot be rebuilt
     */
    private Optional<List<String>> styleChecks(EvaluationProfileEntity profile) {
        try {
            return Optional.of(StyleCheck.fromStored(profile.getStyleChecks()).stream().map(StyleCheck::name).toList());
        } catch (IllegalArgumentException unknown) {
            log.warn("Profile {} stores an unknown style check '{}': left out", profile.getId(),
                    profile.getStyleChecks());
            return Optional.empty();
        }
    }
}
