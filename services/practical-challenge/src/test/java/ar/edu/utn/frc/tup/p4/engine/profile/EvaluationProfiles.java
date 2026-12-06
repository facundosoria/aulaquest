package ar.edu.utn.frc.tup.p4.engine.profile;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;

/**
 * In-memory rubric fixtures used only by the engine's tests. The real
 * rubrics are resolved from persistence once Phase 2 wires it in.
 */
public final class EvaluationProfiles {

    private EvaluationProfiles() {
    }

    /**
     * All four dimensions weigh in evenly, summing to 100 - the case
     * where renormalizing over the applicable dimensions is a no-op.
     */
    public static EvaluationProfile advanced() {
        return EvaluationProfile.builder()
                .id("advanced")
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21-sandbox")
                .correctnessThreshold(BigDecimal.valueOf(60))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(40))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(20))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(20))
                .weight(DimensionType.STYLE, BigDecimal.valueOf(20))
                .build();
    }

    /**
     * Correctness dominates; complexity and performance do not count
     * at all.
     */
    public static EvaluationProfile introductory() {
        return EvaluationProfile.builder()
                .id("introductory")
                .language(ProgrammingLanguage.JAVA)
                .sandboxImageId("java-21-sandbox")
                .correctnessThreshold(BigDecimal.valueOf(50))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(80))
                .weight(DimensionType.PERFORMANCE, BigDecimal.ZERO)
                .weight(DimensionType.COMPLEXITY, BigDecimal.ZERO)
                .weight(DimensionType.STYLE, BigDecimal.valueOf(20))
                .build();
    }
}
