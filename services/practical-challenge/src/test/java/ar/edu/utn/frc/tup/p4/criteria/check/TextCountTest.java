package ar.edu.utn.frc.tup.p4.criteria.check;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.tool.SafeRegex;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/** The text count criterion: the example of the letter e, the interpretation and the ReDoS protection. */
class TextCountTest {

    private final CriterionCheck check = new CriteriaConfiguration().textCountCriterion();

    private final List<SourceFile> files = List.of(
            file("src/A.java", "// eee\nclass A { String e = \"eE\"; }\n"),
            file("src/B.java", "/* eeee */ class B { }\n"),
            file("README.md", "eeeeeeeeee\n"));

    @Test
    void moreThanFortyLettersEIsExpressibleAndExplainedInTheEvidence() {
        Map<String, Object> rubric = Map.of("pattern", "e", "min_count", 41, "case_sensitive", false);

        CriterionOutcome outcome = run(rubric);

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.measures()).containsEntry("count", String.valueOf(count("eee", "classAStringe=eE", "eeee",
                "classB", "eeeeeeeeee")));
        assertThat(outcome.interpretation()).anyMatch(line -> line.contains("3 archivos"))
                .anyMatch(line -> line.contains("Comentarios: se cuentan"))
                .anyMatch(line -> line.contains("no se distinguen"));
        assertThat(outcome.score()).isLessThan(java.math.BigDecimal.valueOf(100));
    }

    @Test
    void commentsCaseAndGlobsChangeTheCountAsTheEvidenceSays() {
        CriterionOutcome all = run(Map.of("pattern", "e", "case_sensitive", false));
        CriterionOutcome noComments = run(Map.of("pattern", "e", "case_sensitive", false, "include_comments", false));
        CriterionOutcome sensitive = run(Map.of("pattern", "e", "case_sensitive", true, "include_comments", false));
        CriterionOutcome onlyJava = run(Map.of("pattern", "e", "file_globs", List.of("**/*.java")));

        assertThat(Integer.parseInt(noComments.measures().get("count")))
                .isLessThan(Integer.parseInt(all.measures().get("count")));
        assertThat(Integer.parseInt(sensitive.measures().get("count")))
                .isLessThan(Integer.parseInt(noComments.measures().get("count")));
        assertThat(onlyJava.measures()).containsEntry("files_counted", "2");
        assertThat(onlyJava.interpretation().get(0)).contains("**/*.java");
    }

    @Test
    void theScoreFallsOutsideTheRangeAndIsFullInsideIt() {
        assertThat(run(Map.of("pattern", "class", "min_count", 1, "max_count", 2)).score())
                .isEqualByComparingTo("100.00");
        assertThat(run(Map.of("pattern", "class", "min_count", 4)).score()).isEqualByComparingTo("50.00");
        assertThat(run(Map.of("pattern", "class", "max_count", 1)).score()).isEqualByComparingTo("50.00");
        assertThat(run(Map.of("pattern", "class", "max_count", 0)).score()).isEqualByComparingTo("0.00");
    }

    @Test
    void anEmptyPatternDoesNotApply() {
        assertThat(run(Map.of()).status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void aRegularExpressionIsValidatedAndLimited() {
        Map<String, Object> bad = defaults();
        bad.putAll(Map.of("pattern", "(", "use_regex", true));
        Map<String, Object> inverted = defaults();
        inverted.putAll(Map.of("pattern", "e", "min_count", 5, "max_count", 2));

        assertThat(check.paramProblems(bad)).containsKey("pattern");
        assertThat(check.paramProblems(inverted)).containsKey("min_count");
        assertThat(SafeRegex.problem("x".repeat(SafeRegex.MAX_PATTERN + 1), false)).isNotNull();
    }

    @Test
    void aHostilePatternNeverHangsAndAnExhaustedBudgetLeavesTheCriterionPending() {
        List<SourceFile> hostile = List.of(file("src/x.js", "a".repeat(60) + "!"));
        Map<String, Object> params = defaults();
        params.putAll(Map.of("pattern", "(a|aa)+$", "use_regex", true));

        // The classic catastrophic pattern ends in a bounded time, whatever it answers.
        assertTimeout(Duration.ofSeconds(10), () -> check.evaluate(new CheckInput(ProgrammingLanguage.JAVASCRIPT,
                hostile, params)));

        // With no time budget the match is abandoned as soon as it reads a few thousand characters.
        TextCountAdapter strict = new TextCountAdapter(ProgrammingLanguage.JAVASCRIPT, new SafeRegex(0));
        Map<String, Object> plain = defaults();
        plain.put("pattern", "a+b");
        plain.put("use_regex", true);
        CriterionOutcome outcome = strict.run(new CheckInput(ProgrammingLanguage.JAVASCRIPT,
                List.of(file("src/y.js", "a".repeat(20_000))), plain));

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.score()).isNull();
        assertThat(outcome.reason()).contains("tardó demasiado");
    }

    @Test
    void aTooLargeTextIsAbandonedToo() {
        List<SourceFile> huge = List.of(file("src/big.js", "a".repeat(SafeRegex.MAX_TEXT + 1)));
        Map<String, Object> params = defaults();
        params.put("pattern", "a");

        assertThat(check.evaluate(new CheckInput(ProgrammingLanguage.JAVASCRIPT, huge, params)).status())
                .isEqualTo(CriterionStatus.PENDING);
    }

    private int count(String... parts) {
        int total = 0;
        for (String part : parts) {
            total += (int) part.chars().filter(character -> character == 'e' || character == 'E').count();
        }
        return total;
    }

    private CriterionOutcome run(Map<String, Object> overrides) {
        Map<String, Object> params = defaults();
        params.putAll(overrides);
        return check.evaluate(new CheckInput(ProgrammingLanguage.JAVA, files, params));
    }

    private Map<String, Object> defaults() {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        return params;
    }

    private SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
