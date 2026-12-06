package ar.edu.utn.frc.tup.p4.engine.feedback;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FeedbackCodesTest {

    @Test
    void everyStageOneKeyResolvesToItsCodeAndParams() {
        assertThat(FeedbackCodes.resolve("feedback.environment", List.of()))
                .hasValueSatisfying(coded -> {
                    assertThat(coded.code()).isEqualTo("PRACTICAL_FEEDBACK_ENVIRONMENT_ERROR");
                    assertThat(coded.params()).isEmpty();
                });
        assertThat(FeedbackCodes.resolve("feedback.pending", null).orElseThrow().code())
                .isEqualTo("PRACTICAL_FEEDBACK_PENDING");
        assertThat(FeedbackCodes.resolve("feedback.allCasesPassed", List.of(4)).orElseThrow())
                .isEqualTo(new FeedbackCodes.Coded("PRACTICAL_FEEDBACK_ALL_CASES_PASSED", Map.of("total", 4)));
        assertThat(FeedbackCodes.resolve("feedback.case.failed", List.of("public")).orElseThrow())
                .isEqualTo(new FeedbackCodes.Coded("PRACTICAL_FEEDBACK_CASE_FAILED", Map.of("caseName", "public")));
        assertThat(FeedbackCodes.resolve("feedback.case.moreFailed", List.of(2)).orElseThrow())
                .isEqualTo(new FeedbackCodes.Coded("PRACTICAL_FEEDBACK_MORE_CASES_FAILED", Map.of("count", 2)));
        assertThat(FeedbackCodes.resolve("feedback.performance", List.of("85.5", "12")).orElseThrow())
                .isEqualTo(new FeedbackCodes.Coded("PRACTICAL_FEEDBACK_PERFORMANCE",
                        Map.of("score", new BigDecimal("85.5"), "averageMs", 12L)));
    }

    @Test
    void theGradeExplanationNotesResolveToTheirCodesAndParams() {
        assertThat(FeedbackCodes.resolve("feedback.styleDeduction", List.of("65", "20", "7")).orElseThrow())
                .isEqualTo(new FeedbackCodes.Coded("PRACTICAL_FEEDBACK_STYLE_DEDUCTION",
                        Map.of("score", 65L, "weight", 20L, "points", 7L)));
        assertThat(FeedbackCodes.resolve("feedback.correctnessGate", List.of("37.5", "50")).orElseThrow())
                .isEqualTo(new FeedbackCodes.Coded("PRACTICAL_FEEDBACK_CORRECTNESS_GATE",
                        Map.of("score", new BigDecimal("37.5"), "minimum", 50L)));
        assertThat(FeedbackCodes.resolve("feedback.styleDeduction", List.of("65", "20"))).isEmpty();
    }

    @Test
    void numericParamThatIsNotANumberStaysAString() {
        assertThat(FeedbackCodes.resolve("feedback.performance", List.of("n/a", "12")).orElseThrow().params())
                .containsEntry("score", "n/a");
    }

    @Test
    void unmappedKeysAndArityMismatchesDegradeToNoCode() {
        assertThat(FeedbackCodes.resolve(null, List.of())).isEmpty();
        assertThat(FeedbackCodes.resolve("static.nesting", List.of(3, 3))).isEmpty();
        assertThat(FeedbackCodes.resolve("feedback.compile.located", List.of("A.java", 1))).isEmpty();
        assertThat(FeedbackCodes.resolve("feedback.case.failed", List.of())).isEmpty();
        assertThat(FeedbackCodes.resolve("feedback.case.failed", List.of("a", "b"))).isEmpty();
        assertThat(FeedbackCodes.resolve("feedback.environment", List.of("unexpected"))).isEmpty();
        assertThat(FeedbackCodes.resolve("feedback.case.failed", java.util.Arrays.asList((Object) null)))
                .isEmpty();
    }

    @Test
    void feedbackItemDerivesCodeAndParamsOnlyFromTheMessageKey() {
        FeedbackItem coded = FeedbackItem.forCase("CASE_FAILED", FeedbackSeverity.ERROR, "public", "stored")
                .withMessage("feedback.case.failed", "public");
        assertThat(coded.code()).isEqualTo("PRACTICAL_FEEDBACK_CASE_FAILED");
        assertThat(coded.params()).containsEntry("caseName", "public");
        FeedbackItem legacy = FeedbackItem.general(FeedbackSource.STATIC, "X", FeedbackSeverity.INFO,
                ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType.STYLE, "stored");
        assertThat(legacy.code()).isNull();
        assertThat(legacy.params()).isNull();
        assertThat(Optional.ofNullable(coded.withMessage("static.nesting", 3).code())).isEmpty();
    }
}
