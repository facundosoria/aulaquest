package ar.edu.utn.frc.tup.p4.inline.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InlineGraderTest {

    private static final List<BugEntry> ONE_BUG = List.of(new BugEntry("b1", new LineRange(5, 7), null));

    private static final List<BugEntry> TWO_BUGS = List.of(
            new BugEntry("b1", new LineRange(5, 6), null),
            new BugEntry("b2", new LineRange(7, 8), null));

    @Test
    void locatesABugOnlyWithTheExactRange() {
        assertThat(InlineGrader.bugsLocated(ONE_BUG, List.of(new LineRange(5, 7)))).isTrue();
        assertThat(InlineGrader.bugsLocated(ONE_BUG, List.of(new LineRange(5, 6)))).isFalse();
        assertThat(InlineGrader.bugsLocated(ONE_BUG, List.of(new LineRange(4, 8)))).isFalse();
        assertThat(InlineGrader.bugsLocated(ONE_BUG, List.of(new LineRange(5, 7), new LineRange(9, 9)))).isFalse();
        assertThat(InlineGrader.bugsLocated(ONE_BUG, List.of())).isFalse();
        assertThat(InlineGrader.bugsLocated(ONE_BUG, null)).isFalse();
    }

    @Test
    void needsAdjacentBugsMarkedAsSeparateRanges() {
        assertThat(InlineGrader.bugsLocated(TWO_BUGS, List.of(new LineRange(7, 8), new LineRange(5, 6)))).isTrue();
        assertThat(InlineGrader.bugsLocated(TWO_BUGS, List.of(new LineRange(5, 8)))).isFalse();
        assertThat(InlineGrader.bugsLocated(TWO_BUGS, List.of(new LineRange(5, 6)))).isFalse();
    }

    @Test
    void neverLocatesAKeyWithoutBugs() {
        assertThat(InlineGrader.bugsLocated(List.of(), List.of())).isFalse();
    }

    @Test
    void gradesOptionBlanksByTheirCorrectOption() {
        List<BlankEntry> blanks = List.of(
                new BlankEntry("a", BlankKind.OPTIONS, List.of("x", "y"), "x", null),
                new BlankEntry("b", BlankKind.OPTIONS, List.of("x", "y"), "y", null));

        Map<String, Boolean> verdicts = InlineGrader.gradeBlanks(blanks, Map.of("a", "x", "b", "x"));

        assertThat(verdicts).containsExactly(Map.entry("a", true), Map.entry("b", false));
        assertThat(InlineGrader.gradeBlanks(blanks, null)).containsValues(false, false);
    }

    @Test
    void gradesWrittenBlanksIgnoringExtraWhitespaceButNotCase() {
        BlankEntry cond = new BlankEntry("cond", BlankKind.FREE_TEXT, List.of(), "i < n", List.of("n > i"));

        assertThat(InlineGrader.blankCorrect(cond, "i<n")).isTrue();
        assertThat(InlineGrader.blankCorrect(cond, "  i   <  n ")).isTrue();
        assertThat(InlineGrader.blankCorrect(cond, "n>i")).isTrue();
        assertThat(InlineGrader.blankCorrect(cond, "I < N")).isFalse();
        assertThat(InlineGrader.blankCorrect(cond, "i <= n")).isFalse();
        assertThat(InlineGrader.blankCorrect(cond, "   ")).isFalse();
        assertThat(InlineGrader.blankCorrect(cond, null)).isFalse();
        assertThat(InlineGrader.normalized("int  x = a[ i ] ;")).isEqualTo("int x=a[i];");
        assertThat(InlineGrader.normalized(null)).isEmpty();
    }

    @Test
    void addsUpTheVerdictsByScoringMode() {
        assertThat(InlineGrader.quality(ScoringMode.PROPORTIONAL, 2, 3)).isEqualByComparingTo(new BigDecimal("66.67"));
        assertThat(InlineGrader.quality(ScoringMode.ALL_OR_NOTHING, 2, 3)).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(InlineGrader.quality(ScoringMode.ALL_OR_NOTHING, 3, 3)).isEqualByComparingTo(new BigDecimal("100"));
        assertThat(InlineGrader.quality(ScoringMode.PROPORTIONAL, 0, 3)).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(InlineGrader.quality(ScoringMode.PROPORTIONAL, 0, 0)).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(InlineGrader.quality(ScoringMode.PROPORTIONAL, 2, 3).scale()).isEqualTo(2);
    }

    @Test
    void numbersAndRendersBlankMarkersInOrderOfAppearance() {
        String source = "a(/*@blank id=y@*/); b(/*@blank id=x@*/); c(/*@blank id=y@*/);";

        assertThat(BlankMarkers.ids(source)).containsExactly("y", "x", "y");
        assertThat(BlankMarkers.numbers(source)).containsExactly(Map.entry("y", 1), Map.entry("x", 2));
        assertThat(BlankMarkers.render(source)).isEqualTo("a([[1]]); b([[2]]); c([[1]]);");
        assertThat(BlankMarkers.render(null)).isEmpty();
        assertThat(BlankMarkers.ids(null)).isEmpty();
    }

    @Test
    void describesAndComparesLineRanges() {
        assertThat(new LineRange(3, 3).label()).isEqualTo("3");
        assertThat(new LineRange(3, 5).label()).isEqualTo("3-5");
        assertThat(new LineRange(0, 2).isWellFormed()).isFalse();
        assertThat(new LineRange(3, 5).overlaps(new LineRange(5, 9))).isTrue();
        assertThat(new LineRange(3, 5).overlaps(new LineRange(6, 9))).isFalse();
    }
}
