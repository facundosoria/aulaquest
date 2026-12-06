package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.CodeReviewValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.FieldIssue;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Pre-write validation of code-review comments: path, line range, text limits and line counting. */
class CodeCommentRulesTest {

    private static final int LINES = 10;

    private static List<String> fields(List<FieldIssue> issues) {
        return issues.stream().map(FieldIssue::field).toList();
    }

    @Test
    void pathMustBePresent() {
        assertThat(CodeCommentRules.pathIssues(null, true, true)).singleElement()
                .extracting(FieldIssue::code).isEqualTo(PracticalErrorCode.VALIDATION_REQUIRED);
        assertThat(CodeCommentRules.pathIssues("  ", true, true)).singleElement()
                .extracting(FieldIssue::code).isEqualTo(PracticalErrorCode.VALIDATION_REQUIRED);
    }

    @Test
    void unsafeOrUnknownPathsAreRejectedAsInvalidValue() {
        assertThat(CodeCommentRules.pathIssues("../etc/passwd", false, true)).singleElement()
                .extracting(FieldIssue::code).isEqualTo(PracticalErrorCode.VALIDATION_INVALID_VALUE);
        assertThat(CodeCommentRules.pathIssues("src/Missing.java", true, false)).singleElement()
                .extracting(FieldIssue::code).isEqualTo(PracticalErrorCode.VALIDATION_INVALID_VALUE);
        assertThat(CodeCommentRules.pathIssues("src/App.java", true, true)).isEmpty();
    }

    @Test
    void missingLinesAreReportedTogetherAndSkipTheRangeChecks() {
        assertThat(fields(CodeCommentRules.rangeIssues(null, null, LINES)))
                .containsExactly("start_line", "end_line");
        assertThat(fields(CodeCommentRules.rangeIssues(3, null, LINES))).containsExactly("end_line");
    }

    @Test
    void validRangeInsideTheFilePasses() {
        assertThat(CodeCommentRules.rangeIssues(1, LINES, LINES)).isEmpty();
        assertThat(CodeCommentRules.rangeIssues(4, 4, LINES)).isEmpty();
    }

    @Test
    void startBeforeTheFirstLineOrAfterTheLastIsRejectedWithBounds() {
        assertThat(CodeCommentRules.rangeIssues(0, 3, LINES)).singleElement().satisfies(issue -> {
            assertThat(issue.field()).isEqualTo("start_line");
            assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_OUT_OF_RANGE);
            assertThat(issue.params()).containsEntry("min", 1).containsEntry("max", LINES);
        });
        assertThat(fields(CodeCommentRules.rangeIssues(LINES + 1, LINES + 1, LINES)))
                .contains("start_line");
    }

    @Test
    void endBeforeStartOrPastTheEndOfTheFileIsRejected() {
        assertThat(fields(CodeCommentRules.rangeIssues(5, 4, LINES))).containsExactly("end_line");
        assertThat(fields(CodeCommentRules.rangeIssues(5, LINES + 1, LINES))).containsExactly("end_line");
    }

    @Test
    void unknownLineCountSkipsTheUpperBoundAndReportsOnlyTheMinimum() {
        assertThat(CodeCommentRules.rangeIssues(1, 9_999, CodeCommentRules.UNKNOWN_LINE_COUNT)).singleElement()
                .satisfies(issue -> assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_TOO_LONG));
        assertThat(CodeCommentRules.rangeIssues(1, 50, CodeCommentRules.UNKNOWN_LINE_COUNT)).isEmpty();
        assertThat(CodeCommentRules.rangeIssues(0, 1, CodeCommentRules.UNKNOWN_LINE_COUNT)).singleElement()
                .satisfies(issue -> assertThat(issue.params()).containsOnlyKeys("min"));
    }

    @Test
    void rangeSpanningMoreThanTwoHundredLinesIsTooLong() {
        int max = CodeCommentRules.MAX_RANGE_LINES;

        assertThat(CodeCommentRules.rangeIssues(1, max, 1_000)).isEmpty();
        assertThat(CodeCommentRules.rangeIssues(1, max + 1, 1_000)).singleElement().satisfies(issue -> {
            assertThat(issue.field()).isEqualTo("end_line");
            assertThat(issue.code()).isEqualTo(PracticalErrorCode.VALIDATION_TOO_LONG);
            assertThat(issue.params()).containsEntry("max", max);
        });
    }

    @Test
    void bodyIsRequiredAndLimited() {
        assertThat(fields(CodeCommentRules.textIssues(null, null))).containsExactly("body");
        assertThat(fields(CodeCommentRules.textIssues("", null))).containsExactly("body");
        assertThat(CodeCommentRules.textIssues("x".repeat(CodeCommentRules.MAX_BODY_LENGTH), null)).isEmpty();
        assertThat(CodeCommentRules.textIssues("x".repeat(CodeCommentRules.MAX_BODY_LENGTH + 1), null))
                .singleElement().extracting(FieldIssue::code).isEqualTo(PracticalErrorCode.VALIDATION_TOO_LONG);
    }

    @Test
    void emptySuggestionIsValidBecauseItRemovesTheRange() {
        assertThat(CodeCommentRules.textIssues("remove this", "")).isEmpty();
    }

    @Test
    void oversizedSuggestionAndBodyAreBothReported() {
        List<FieldIssue> issues = CodeCommentRules.textIssues("x".repeat(CodeCommentRules.MAX_BODY_LENGTH + 1),
                "y".repeat(CodeCommentRules.MAX_SUGGESTION_LENGTH + 1));

        assertThat(fields(issues)).containsExactly("body", "suggestion");
    }

    @Test
    void summaryIsOptionalButLimited() {
        assertThat(CodeCommentRules.summaryIssues(null)).isEmpty();
        assertThat(CodeCommentRules.summaryIssues("x".repeat(CodeCommentRules.MAX_SUMMARY_LENGTH))).isEmpty();
        assertThat(fields(CodeCommentRules.summaryIssues("x".repeat(CodeCommentRules.MAX_SUMMARY_LENGTH + 1))))
                .containsExactly("summary");
    }

    @Test
    void ensureValidThrowsListingEveryIssue() {
        assertThatCode(() -> CodeCommentRules.ensureValid(List.of())).doesNotThrowAnyException();
        List<FieldIssue> issues = CodeCommentRules.rangeIssues(null, null, LINES);
        assertThatThrownBy(() -> CodeCommentRules.ensureValid(issues))
                .isInstanceOf(CodeReviewValidationException.class);
    }

    @Test
    void lineCountMatchesWhatAnEditorShows() {
        assertThat(CodeCommentRules.lineCount("")).isZero();
        assertThat(CodeCommentRules.lineCount("a")).isEqualTo(1);
        assertThat(CodeCommentRules.lineCount("a\n")).isEqualTo(1);
        assertThat(CodeCommentRules.lineCount("a\nb")).isEqualTo(2);
        assertThat(CodeCommentRules.lineCount("a\n\n")).isEqualTo(2);
        assertThat(CodeCommentRules.lineCount("\n")).isEqualTo(1);
    }
}
