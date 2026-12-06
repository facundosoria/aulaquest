package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The pre-write checks of a grade adjustment: grade range and precision, reason and minimums waiver. */
class GradeAdjustmentRulesTest {

    @ParameterizedTest
    @ValueSource(strings = {"0", "100", "55.5", "99.99", "100.00", "12.500", "0.00"})
    void acceptsGradesInRangeWithAtMostTwoDecimals(String quality) {
        assertThat(GradeAdjustmentRules.qualityIssues(new BigDecimal(quality))).isEmpty();
    }

    @Test
    void nullGradeIsRequired() {
        assertThat(GradeAdjustmentRules.qualityIssues(null)).singleElement().satisfies(issue -> {
            assertThat(issue.field()).isEqualTo("quality");
            assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_REQUIRED);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "100.01", "-5", "1000"})
    void gradesOutsideZeroToOneHundredReportTheBounds(String quality) {
        assertThat(GradeAdjustmentRules.qualityIssues(new BigDecimal(quality))).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_OUT_OF_RANGE);
            assertThat(issue.params()).containsEntry("min", BigDecimal.ZERO)
                    .containsEntry("max", BigDecimal.valueOf(100));
        });
    }

    @Test
    void gradeWithMoreThanTwoDecimalsIsRejectedNotRounded() {
        assertThat(GradeAdjustmentRules.qualityIssues(new BigDecimal("55.555"))).singleElement().satisfies(issue -> {
            assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_INVALID_FORMAT);
            assertThat(issue.params()).containsEntry("max", 2);
        });
    }

    @Test
    void trailingZerosDoNotCountAsPrecision() {
        assertThat(GradeAdjustmentRules.qualityIssues(new BigDecimal("55.5000"))).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\n\t"})
    void blankReasonBecomesTheFixedDefault(String reason) {
        assertThat(GradeAdjustmentRules.reasonText(reason)).isEqualTo(GradeAdjustmentRules.DEFAULT_REASON);
    }

    @Test
    void nullReasonBecomesTheFixedDefault() {
        assertThat(GradeAdjustmentRules.reasonText(null)).isEqualTo(GradeAdjustmentRules.DEFAULT_REASON);
    }

    @Test
    void reasonIsStripped() {
        assertThat(GradeAdjustmentRules.reasonText("  fair  ")).isEqualTo("fair");
    }

    @Test
    void reasonLimitIsCountedInCodePointsNotUtf16Units() {
        // An emoji is two UTF-16 chars but one code point, so 2000 of them are still valid.
        String emojis = "😀".repeat(GradeAdjustmentRules.MAX_REASON_LENGTH);

        assertThat(GradeAdjustmentRules.reasonIssues(emojis)).isEmpty();
        assertThat(GradeAdjustmentRules.reasonIssues(emojis + "a")).singleElement().satisfies(issue -> {
            assertThat(issue.field()).isEqualTo("reason");
            assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_TOO_LONG);
            assertThat(issue.params()).containsEntry("max", GradeAdjustmentRules.MAX_REASON_LENGTH);
        });
    }

    @Test
    void waiverIsOnlyValidWhenTheMotorClosedWithFailedMinimums() {
        assertThat(GradeAdjustmentRules.waiverIssues(true, false)).isEmpty();
        assertThat(GradeAdjustmentRules.waiverIssues(false, null)).isEmpty();
        assertThat(GradeAdjustmentRules.waiverIssues(false, true)).isEmpty();
    }

    @Test
    void waiverWithoutFailedMinimumsIsRejected() {
        for (Boolean met : new Boolean[] {true, null}) {
            assertThat(GradeAdjustmentRules.waiverIssues(true, met)).singleElement().satisfies(issue -> {
                assertThat(issue.field()).isEqualTo("minimums_waived");
                assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_INVALID_VALUE);
            });
        }
    }

    @Test
    void ensureValidThrowsOnlyWhenThereAreIssues() {
        assertThatCode(() -> GradeAdjustmentRules.ensureValid(List.of())).doesNotThrowAnyException();
        List<FieldIssue> issues = GradeAdjustmentRules.qualityIssues(null);
        assertThatThrownBy(() -> GradeAdjustmentRules.ensureValid(issues))
                .isInstanceOf(GradeAdjustmentValidationException.class);
    }
}
