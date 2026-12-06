package ar.edu.utn.frc.tup.p4.engine.profile;

import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.math.BigDecimal;

/**
 * Suggested rubric for a C# challenge that scores more than correctness: correctness keeps the most
 * weight and complexity and style take part with lower ones. Performance is absent because C# has no
 * calibrated times.
 *
 * <p>This is a suggestion only: nothing wires it as a default, and an existing C# challenge keeps its
 * correctness-only rubric until a professor selects these weights explicitly.
 */
@SuppressWarnings("PMD.CommentSize")
public final class CSharpEvaluationPreset {

    /** Stable id of the suggested rubric, so a caller can name it. */
    public static final String ID = "csharp-static-suggested";

    /** Version of the suggested rubric. */
    public static final int VERSION = 1;

    /** Weight of the correctness dimension. */
    private static final BigDecimal CORRECTNESS_WEIGHT = BigDecimal.valueOf(60);

    /** Weight of the complexity dimension. */
    private static final BigDecimal COMPLEXITY_WEIGHT = BigDecimal.valueOf(20);

    /** Weight of the style dimension. */
    private static final BigDecimal STYLE_WEIGHT = BigDecimal.valueOf(20);

    /** Minimum correctness below which the quality does not credit the other dimensions. */
    private static final BigDecimal CORRECTNESS_THRESHOLD = BigDecimal.valueOf(50);

    private CSharpEvaluationPreset() {
    }

    /**
     * Builds a fresh instance of the suggested rubric. The caller owns it and may adjust it; the
     * preset itself is never applied automatically.
     * @return the suggested rubric for a C# challenge
     */
    public static EvaluationProfile suggested() {
        return EvaluationProfile.builder()
                .id(ID)
                .version(VERSION)
                .language(ProgrammingLanguage.CSHARP)
                .correctnessThreshold(CORRECTNESS_THRESHOLD)
                .weight(DimensionType.CORRECTNESS, CORRECTNESS_WEIGHT)
                .weight(DimensionType.COMPLEXITY, COMPLEXITY_WEIGHT)
                .weight(DimensionType.STYLE, STYLE_WEIGHT)
                .styleChecks(StyleCheck.defaults())
                .build();
    }
}
