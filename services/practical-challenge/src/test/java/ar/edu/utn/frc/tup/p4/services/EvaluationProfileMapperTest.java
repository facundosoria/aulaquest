package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class EvaluationProfileMapperTest {

    private final EvaluationProfileMapper mapper = new EvaluationProfileMapper();

    @Test
    void rebuildsTheRubricFromTheStoredProfileAndItsWeights() {
        EvaluationProfileEntity entity = profile(50.0);
        List<ProfileDimensionWeightEntity> weights = List.of(
                weight("CORRECTNESS", 80), weight("STYLE", 20));

        EvaluationProfile profile = mapper.toProfile(entity, weights);

        assertEquals("introductory", profile.getId());
        assertEquals(2, profile.getVersion());
        assertEquals(ProgrammingLanguage.JAVA, profile.getLanguage());
        assertEquals("java-21-sandbox", profile.getSandboxImageId());
        assertEquals(0, BigDecimal.valueOf(50).compareTo(profile.getCorrectnessThreshold()));
        assertEquals(0, BigDecimal.valueOf(80).compareTo(profile.weightOf(DimensionType.CORRECTNESS)));
        assertEquals(0, BigDecimal.ZERO.compareTo(profile.weightOf(DimensionType.PERFORMANCE)));
    }

    @Test
    void aProfileWithoutThresholdCapsNothing() {
        EvaluationProfile profile = mapper.toProfile(profile(null), List.of());

        assertEquals(0, BigDecimal.ZERO.compareTo(profile.getCorrectnessThreshold()));
    }

    private EvaluationProfileEntity profile(Double threshold) {
        return EvaluationProfileEntity.builder()
                .name("introductory")
                .version(2)
                .correctnessThreshold(threshold)
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21-sandbox")
                .active(true)
                .build();
    }

    private ProfileDimensionWeightEntity weight(String dimension, int weight) {
        return ProfileDimensionWeightEntity.builder().dimension(dimension).weight(weight).build();
    }
}
