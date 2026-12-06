package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdEngine;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdResult;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdRule;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdUnavailableException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pieces every Java criterion shares: how a share of good units or a discount per violation becomes a
 * score, how the evidence is ordered, and how a run of PMD that could not finish is reported.
 */
@SuppressWarnings("PMD.CommentSize")
final class JavaCriterionSupport {

    /** Reason when the solution has no Java file. */
    static final String NO_JAVA = "No hay archivos Java para analizar";

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Score of a criterion with nothing to report. */
    private static final long FULL_SCORE = 100L;

    /** Decimal places of a score. */
    private static final int SCALE = 2;

    /** First whole number of a text. */
    private static final Pattern FIRST_NUMBER = Pattern.compile("(\\d+)");

    private JavaCriterionSupport() {
    }

    /**
     * Share of units without a problem, as a score.
     * @param units how many units were looked at, more than zero
     * @param bad how many of them have a problem
     * @return {@code 100 * (units - bad) / units}, between 0 and 100
     */
    static BigDecimal proportion(int units, int bad) {
        int good = Math.max(0, units - Math.min(units, bad));
        return HUNDRED.multiply(BigDecimal.valueOf(good)).divide(BigDecimal.valueOf(units), SCALE,
                RoundingMode.HALF_UP);
    }

    /**
     * Score that loses a fixed number of points per violation, down to zero.
     * @param violations how many violations there are
     * @param pointsEach points lost by each one
     * @return {@code max(0, 100 - pointsEach * violations)}
     */
    static BigDecimal discount(int violations, int pointsEach) {
        long lost = (long) violations * pointsEach;
        return BigDecimal.valueOf(Math.max(0L, FULL_SCORE - lost)).setScale(SCALE, RoundingMode.HALF_UP);
    }

    /**
     * A run of PMD that could not give an answer.
     * @param unavailable why
     * @return the pending outcome, which is never zero
     */
    static CriterionOutcome pending(PmdUnavailableException unavailable) {
        return CriterionOutcome.pending(unavailable.getMessage(), PmdEngine.TOOL, PmdEngine.version());
    }

    /**
     * A scored outcome backed by PMD.
     * @param score the score
     * @param findings the findings, in any order
     * @param interpretation how the criterion was read
     * @param measures raw numbers behind the score
     * @return the outcome, with the findings sorted so the result is deterministic
     */
    static CriterionOutcome completed(BigDecimal score, List<Evidence> findings, List<String> interpretation,
            Map<String, String> measures) {
        List<Evidence> ordered = new ArrayList<>(findings);
        ordered.sort(Comparator.comparing((Evidence evidence) -> String.valueOf(evidence.file()))
                .thenComparing(evidence -> evidence.line() == null ? 0 : evidence.line())
                .thenComparing(Evidence::rule).thenComparing(Evidence::message));
        return CriterionOutcome.completed(score, Applicability.APPLICABLE, ordered, interpretation, measures,
                PmdEngine.TOOL, PmdEngine.version());
    }

    /**
     * Lines that tell how the analysis was done.
     * @param result what PMD found
     * @param rules the rules that ran
     * @return the first lines of the interpretation
     */
    static List<String> header(PmdResult result, List<PmdRule> rules) {
        List<String> lines = new ArrayList<>();
        lines.add("Se analizaron " + result.filesAnalyzed() + " archivos Java con PMD " + PmdEngine.version()
                + "; el código no se ejecuta");
        if (!result.unparsedFiles().isEmpty()) {
            lines.add("No se pudieron leer por errores de sintaxis: " + String.join(", ", result.unparsedFiles()));
        }
        lines.add("Reglas: " + String.join(", ", rules.stream().map(PmdRule::name).distinct().toList()));
        return lines;
    }

    /**
     * First whole number in a text.
     * @param text the text
     * @param fallback value when there is none
     * @return the number
     */
    static int firstNumber(String text, int fallback) {
        Matcher matcher = FIRST_NUMBER.matcher(text == null ? "" : text);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : fallback;
    }

    /**
     * Last whole number in a text.
     * @param text the text
     * @param fallback value when there is none
     * @return the number
     */
    static int lastNumber(String text, int fallback) {
        Matcher matcher = FIRST_NUMBER.matcher(text == null ? "" : text);
        int found = fallback;
        while (matcher.find()) {
            found = Integer.parseInt(matcher.group(1));
        }
        return found;
    }
}
