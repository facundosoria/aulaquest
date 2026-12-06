package ar.edu.utn.frc.tup.p4.assessment.regrade.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.domain.exception.RegradeConflictException;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.CodeComment;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pure rules of the suggestion applier: ranges, removals, overlaps, line endings and the refusals
 * that keep a copy from silently differing from the review.
 */
class SuggestionApplierTest {

    private static final String MAIN = "src/Main.java";
    private static final String OTHER = "src/Other.java";
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Test
    void replacesOneLineAndKeepsTheFinalNewline() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\nb\nc\n"),
                List.of(comment(MAIN, 2, 2, "B")));

        assertThat(out.get(0).getContent()).isEqualTo("a\nB\nc\n");
    }

    @Test
    void replacesAWholeRangeWithOneSuggestion() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\nb\nc\n"),
                List.of(comment(MAIN, 1, 2, "X")));

        assertThat(out.get(0).getContent()).isEqualTo("X\nc\n");
    }

    @Test
    void anEmptySuggestionRemovesTheRange() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\nb\nc\n"),
                List.of(comment(MAIN, 2, 2, "")));

        assertThat(out.get(0).getContent()).isEqualTo("a\nc\n");
    }

    @Test
    void removingEveryLineLeavesAnEmptyFile() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\n"),
                List.of(comment(MAIN, 1, 1, "")));

        assertThat(out.get(0).getContent()).isEmpty();
    }

    @Test
    void aMultiLineSuggestionWithItsOwnTrailingNewlineAddsExactlyItsLines() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\nb\nc\n"),
                List.of(comment(MAIN, 1, 1, "X\nY\n")));

        assertThat(out.get(0).getContent()).isEqualTo("X\nY\nb\nc\n");
    }

    @Test
    void suggestionsOfSeveralFilesRewriteOnlyTheirOwnFiles() {
        List<SourceFile> input = List.of(file(MAIN, "a\nb\n"), file(OTHER, "x\ny\n"));

        List<SourceFile> out = SuggestionApplier.apply(input, List.of(comment(MAIN, 1, 1, "A"),
                comment(OTHER, 2, 2, "Y2")));

        assertThat(out).extracting(SourceFile::getPath).containsExactly(MAIN, OTHER);
        assertThat(out.get(0).getContent()).isEqualTo("A\nb\n");
        assertThat(out.get(1).getContent()).isEqualTo("x\nY2\n");
    }

    @Test
    void bottomUpApplicationKeepsTheLineNumbersOfTheOthers() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\nb\nc\nd\n"),
                List.of(comment(MAIN, 1, 1, "p\nq"), comment(MAIN, 3, 3, "Z")));

        assertThat(out.get(0).getContent()).isEqualTo("p\nq\nb\nZ\nd\n");
    }

    @Test
    void contiguousRangesAreAllowed() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\nb\nc\n"),
                List.of(comment(MAIN, 1, 1, "X"), comment(MAIN, 2, 2, "Y")));

        assertThat(out.get(0).getContent()).isEqualTo("X\nY\nc\n");
    }

    @Test
    void overlappingSuggestionsAreRejectedNamingBothComments() {
        CodeComment first = comment(MAIN, 1, 2, "X");
        CodeComment second = comment(MAIN, 2, 3, "Y");
        List<CodeComment> comments = List.of(first, second);

        assertThatThrownBy(() -> SuggestionApplier.apply(files(MAIN, "a\nb\nc\n"), comments))
                .isInstanceOf(RegradeConflictException.class)
                .hasMessageContaining(first.commentId().toString())
                .hasMessageContaining(second.commentId().toString());
    }

    @Test
    void crlfFilesKeepTheirLineEndingAndFinalNewline() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\r\nb\r\n"),
                List.of(comment(MAIN, 1, 1, "A")));

        assertThat(out.get(0).getContent()).isEqualTo("A\r\nb\r\n");
    }

    @Test
    void aCrlfSuggestionInAnLfFileIsNormalizedToLf() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\nb\n"),
                List.of(comment(MAIN, 1, 1, "X\r\nY")));

        assertThat(out.get(0).getContent()).isEqualTo("X\nY\nb\n");
    }

    @Test
    void aFileWithoutAFinalNewlineKeepsItsEnding() {
        List<SourceFile> out = SuggestionApplier.apply(files(MAIN, "a\nb"),
                List.of(comment(MAIN, 2, 2, "B")));

        assertThat(out.get(0).getContent()).isEqualTo("a\nB");
    }

    @Test
    void aPathThatIsNotInTheSubmissionIsRejected() {
        List<CodeComment> comments = List.of(comment("src/Missing.java", 1, 1, "X"));

        assertThatThrownBy(() -> SuggestionApplier.apply(files(MAIN, "a\n"), comments))
                .isInstanceOf(RegradeConflictException.class)
                .hasMessageContaining("src/Missing.java");
    }

    @Test
    void aRangeBeyondTheEndOfTheFileIsRejected() {
        List<CodeComment> comments = List.of(comment(MAIN, 3, 4, "X"));

        assertThatThrownBy(() -> SuggestionApplier.apply(files(MAIN, "a\nb\nc\n"), comments))
                .isInstanceOf(RegradeConflictException.class);
    }

    @Test
    void aRangeInAnEmptyFileIsRejected() {
        List<CodeComment> comments = List.of(comment(MAIN, 1, 1, "X"));

        assertThatThrownBy(() -> SuggestionApplier.apply(files(MAIN, ""), comments))
                .isInstanceOf(RegradeConflictException.class);
    }

    @Test
    void aReviewWithoutSuggestionsHasNothingToRegrade() {
        List<CodeComment> comments = List.of(comment(MAIN, 1, 1, null));

        assertThatThrownBy(() -> SuggestionApplier.apply(files(MAIN, "a\n"), comments))
                .isInstanceOf(RegradeConflictException.class)
                .hasMessage(SuggestionApplier.NOTHING_TO_REGRADE);
    }

    @Test
    void anEmptyReviewHasNothingToRegrade() {
        assertThatThrownBy(() -> SuggestionApplier.apply(files(MAIN, "a\n"), List.of()))
                .isInstanceOf(RegradeConflictException.class)
                .hasMessage(SuggestionApplier.NOTHING_TO_REGRADE);
    }

    @Test
    void theInputFilesAreNotChanged() {
        List<SourceFile> input = files(MAIN, "a\nb\n");

        SuggestionApplier.apply(input, List.of(comment(MAIN, 1, 1, "X")));

        assertThat(input.get(0).getContent()).isEqualTo("a\nb\n");
    }

    private static List<SourceFile> files(String path, String content) {
        return List.of(file(path, content));
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }

    private static CodeComment comment(String path, int start, int end, String suggestion) {
        return new CodeComment(UUID.randomUUID(), UUID.randomUUID(), path, start, end, "Change this.", suggestion,
                NOW, NOW);
    }
}
