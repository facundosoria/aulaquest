package ar.edu.utn.frc.tup.p4.inline.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic grading of inline challenges. Bug hunting is all-or-nothing:
 * the marked ranges must equal the professor's ranges as a set, exactly.
 * Blanks are graded one by one and added up by the scoring mode.
 */

public final class InlineGrader {

    /**
     * Full marks.
     */
    public static final BigDecimal FULL = new BigDecimal("100.00");

    /**
     * No marks.
     */
    public static final BigDecimal NONE = new BigDecimal("0.00");

    /**
     * Decimals of a quality, as Motor accepts it.
     */
    private static final int SCALE = 2;

    /**
     * Runs of whitespace, folded into one space.
     */
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /**
     * Whitespace around a symbol, which does not change the code.
     */
    private static final Pattern AROUND_SYMBOL = Pattern.compile(" ?([^\\w ]) ?");

    private InlineGrader() {
    }

    /**
     * Tells whether the marked ranges locate every bug exactly: no range
     * missing, no partial range and no extra range.
     * @param bugs the bugs of the answer key
     * @param marked the ranges the student marked
     * @return true when both sets of ranges are equal
     */
    public static boolean bugsLocated(List<BugEntry> bugs, List<LineRange> marked) {
        Set<LineRange> expected = new HashSet<>();
        bugs.forEach(bug -> expected.add(bug.lines()));
        Set<LineRange> answered = marked == null ? Set.of() : new HashSet<>(marked);
        return !expected.isEmpty() && expected.equals(answered);
    }

    /**
     * Tells whether a blank was answered right.
     * @param blank the blank of the answer key
     * @param answer the option picked or the text written, may be null
     * @return true for the correct option or an accepted text
     */
    public static boolean blankCorrect(BlankEntry blank, String answer) {
        if (answer == null) {
            return false;
        }
        if (blank.kind() == BlankKind.OPTIONS) {
            return answer.equals(blank.correct());
        }
        // A written answer is compared ignoring extra whitespace, also around
        // symbols (i<n is i < n), and keeping the case, as code is.
        String written = normalized(answer);
        return !written.isEmpty() && (written.equals(normalized(blank.correct()))
                || blank.accepted().stream().anyMatch(text -> written.equals(normalized(text))));
    }

    /**
     * Folds the whitespace of a written answer that does not change the code.
     * @param text the text, may be null
     * @return the text without extra whitespace, empty for null
     */
    public static String normalized(String text) {
        if (text == null) {
            return "";
        }
        String folded = WHITESPACE.matcher(text.strip()).replaceAll(" ");
        return AROUND_SYMBOL.matcher(folded).replaceAll("$1");
    }

    /**
     * Grades the blanks of a code completion answer.
     * @param blanks the blanks of the answer key
     * @param answers the answer of each blank, by blank id
     * @return the verdict of each blank, by blank id
     */
    public static Map<String, Boolean> gradeBlanks(List<BlankEntry> blanks, Map<String, String> answers) {
        Map<String, Boolean> verdicts = new LinkedHashMap<>();
        Map<String, String> given = answers == null ? Map.of() : answers;
        blanks.forEach(blank -> verdicts.put(blank.id(), blankCorrect(blank, given.get(blank.id()))));
        return verdicts;
    }

    /**
     * Adds up item verdicts into a quality from 0 to 100.
     * @param mode how the items add up
     * @param correct how many items are correct
     * @param total how many items there are
     * @return the quality, with two decimals
     */
    public static BigDecimal quality(ScoringMode mode, int correct, int total) {
        if (total <= 0 || correct <= 0) {
            return NONE;
        }
        if (correct >= total) {
            return FULL;
        }
        if (mode == ScoringMode.ALL_OR_NOTHING) {
            return NONE;
        }
        return FULL.multiply(BigDecimal.valueOf(correct))
                .divide(BigDecimal.valueOf(total), SCALE, RoundingMode.HALF_UP);
    }
}
