package ar.edu.utn.frc.tup.p4.criteria.check.sql;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaCatalog;
import ar.edu.utn.frc.tup.p4.criteria.catalog.CriteriaConfiguration;
import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.CriterionCheck;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaEvaluator;
import ar.edu.utn.frc.tup.p4.criteria.eval.CriteriaReport;
import ar.edu.utn.frc.tup.p4.criteria.golden.CoverageFixtures;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionStatus;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;
import ar.edu.utn.frc.tup.p4.criteria.model.PendingPolicy;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Los criterios de calidad SQL sobre consultas buenas y malas, una consulta que no se puede leer y el catálogo de
 * los demás lenguajes, que no cambia.
 */
class SqlCriteriaTest {

    private static final String GOOD = """
            SELECT stu.name AS student_name, AVG(grd.value) AS average
            FROM students AS stu
            JOIN grades AS grd ON grd.student_id = stu.id
            WHERE stu.active = 1
            GROUP BY stu.name
            HAVING AVG(grd.value) > 6
            ORDER BY average DESC;
            """;

    private static final String EXISTS = """
            SELECT stu.name
            FROM students stu
            WHERE EXISTS (SELECT * FROM grades grd WHERE grd.student_id = stu.id);
            """;

    private final CriteriaCatalog catalog = new CriteriaConfiguration().criteriaCatalog();

    @Test
    void aGoodQueryHasNoFindingInAnyCriterion() {
        for (String id : List.of("sql_no_select_star", "sql_explicit_joins", "sql_clear_aliases")) {
            CriterionOutcome outcome = run(id, sql(GOOD), Map.of());

            assertThat(outcome.status()).as(id).isEqualTo(CriterionStatus.COMPLETED);
            assertThat(outcome.score()).as(id).isEqualByComparingTo("100");
            assertThat(outcome.evidence()).as(id).isEmpty();
        }
    }

    @Test
    void selectStarIsFoundWithItsLine() {
        CriterionOutcome outcome = run("sql_no_select_star", CoverageFixtures.sql(), Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("0");
        assertThat(summary(outcome)).containsExactly("answer.sql:1 select_star La consulta usa SELECT *: nombrá las "
                + "columnas que necesitás");
    }

    @Test
    void selectStarInsideExistsIsAllowedUnlessTheRubricSaysOtherwise() {
        assertThat(run("sql_no_select_star", sql(EXISTS), Map.of()).score()).isEqualByComparingTo("100");

        CriterionOutcome strict = run("sql_no_select_star", sql(EXISTS), Map.of("allow_in_exists", false));

        assertThat(strict.score()).isEqualByComparingTo("50");
        assertThat(strict.evidence()).hasSize(1);
    }

    @Test
    void aCommaInTheFromIsAnImplicitJoin() {
        CriterionOutcome outcome = run("sql_explicit_joins", CoverageFixtures.sql(), Map.of());

        assertThat(outcome.score()).isEqualByComparingTo("0");
        assertThat(summary(outcome)).hasSize(1).first().asString().contains("implicit_join");
    }

    @Test
    void aQueryOverASingleTableHasNothingToJoin() {
        assertThat(run("sql_explicit_joins", sql("SELECT name FROM students;"), Map.of()).status())
                .isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void shortAliasesAreFoundAndTheAllowedOnesAreSkipped() {
        CriterionOutcome strict = run("sql_clear_aliases", CoverageFixtures.sql(), Map.of());
        CriterionOutcome lenient = run("sql_clear_aliases", CoverageFixtures.sql(),
                Map.of("allowed_short_aliases", List.of("s", "g")));

        assertThat(summary(strict)).anyMatch(line -> line.contains("El alias 's' de la tabla es demasiado corto"))
                .anyMatch(line -> line.contains("El alias 'g' de la tabla es demasiado corto"));
        assertThat(strict.score()).isEqualByComparingTo("0");
        assertThat(lenient.score()).isEqualByComparingTo("100");
    }

    @Test
    void requiredClausesScoreTheShareThatAppears() {
        CriterionOutcome good = run("sql_required_clauses", sql(GOOD), Map.of("required_clauses",
                List.of("GROUP BY", "HAVING", "ORDER BY", "JOIN")));
        CriterionOutcome bad = run("sql_required_clauses", CoverageFixtures.sql(), Map.of("required_clauses",
                List.of("GROUP BY", "JOIN", "ORDER BY", "WHERE")));

        assertThat(good.score()).isEqualByComparingTo("100");
        assertThat(bad.score()).isEqualByComparingTo("50");
        assertThat(summary(bad)).anyMatch(line -> line.contains("La consigna pide usar GROUP BY"))
                .anyMatch(line -> line.contains("La consigna pide usar JOIN"));
    }

    @Test
    void noRequirementMeansNothingToMeasure() {
        assertThat(run("sql_required_clauses", sql(GOOD), Map.of()).status())
                .isEqualTo(CriterionStatus.NOT_APPLICABLE);
        assertThat(run("sql_forbidden_constructs", sql(GOOD), Map.of()).status())
                .isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void forbiddenConstructsAreDistinctSubqueriesCorrelationsAndUnions() {
        CriterionOutcome distinct = run("sql_forbidden_constructs",
                sql("SELECT DISTINCT stu.name FROM students stu;"), Map.of("forbidden_constructs", List.of("DISTINCT")));
        CriterionOutcome correlated = run("sql_forbidden_constructs", sql(EXISTS),
                Map.of("forbidden_constructs", List.of("CORRELATED_SUBQUERY", "SUBQUERY")));
        CriterionOutcome uncorrelated = run("sql_forbidden_constructs",
                sql("SELECT stu.name FROM students stu WHERE stu.id IN (SELECT grd.student_id FROM grades grd);"),
                Map.of("forbidden_constructs", List.of("CORRELATED_SUBQUERY")));
        CriterionOutcome union = run("sql_forbidden_constructs",
                sql("SELECT stu.name FROM students stu UNION SELECT tea.name FROM teachers tea;"),
                Map.of("forbidden_constructs", List.of("UNION")));

        assertThat(distinct.score()).isEqualByComparingTo("75");
        assertThat(correlated.score()).isEqualByComparingTo("50");
        assertThat(summary(correlated)).anyMatch(line -> line.contains("correlated_subquery"))
                .anyMatch(line -> line.contains("subquery"));
        assertThat(uncorrelated.score()).isEqualByComparingTo("100");
        assertThat(union.score()).isEqualByComparingTo("75");
    }

    @Test
    void aQueryThatDoesNotParseIsPendingAndExplained() {
        CriterionOutcome outcome = run("sql_no_select_star", sql("SELEC name FRM students;"), Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.PENDING);
        assertThat(outcome.reason()).startsWith("No se pudo leer answer.sql como SQL");
    }

    @Test
    void sqlServerSyntaxIsRead() {
        CriterionOutcome outcome = run("sql_no_select_star", sql("SELECT TOP 5 [name] FROM [students] ORDER BY [name];"),
                Map.of());

        assertThat(outcome.status()).isEqualTo(CriterionStatus.COMPLETED);
        assertThat(outcome.score()).isEqualByComparingTo("100");
    }

    @Test
    void withoutAnSqlFileThereIsNothingToAnalyze() {
        assertThat(run("sql_no_select_star", List.of(file("README.md", "# hola")), Map.of()).status())
                .isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void theSqlCriteriaStayOutOfEveryOtherLanguage() {
        for (ProgrammingLanguage language : List.of(ProgrammingLanguage.JAVA, ProgrammingLanguage.CSHARP,
                ProgrammingLanguage.JAVASCRIPT, ProgrammingLanguage.TYPESCRIPT)) {
            assertThat(catalog.descriptorsFor(language)).extracting(descriptor -> descriptor.id())
                    .noneMatch(id -> id.startsWith("sql_"));
        }
        assertThat(catalog.descriptorsFor(ProgrammingLanguage.SQL)).extracting(descriptor -> descriptor.id())
                .containsExactlyInAnyOrder("sql_clear_aliases", "sql_explicit_joins", "sql_forbidden_constructs",
                        "sql_no_select_star", "sql_required_clauses");
        assertThat(catalog.find("sql_no_select_star").orElseThrow().descriptor()
                .supportFor(ProgrammingLanguage.SQL).applicability()).isEqualTo(Applicability.APPLICABLE);
    }

    @Test
    void aJavaSolutionNeverRunsAnSqlCriterion() {
        CriterionCheck check = catalog.find("sql_no_select_star").orElseThrow();

        assertThat(check.evaluate(new CheckInput(ProgrammingLanguage.JAVA, CoverageFixtures.sql(),
                defaults(check, Map.of()))).status()).isEqualTo(CriterionStatus.NOT_APPLICABLE);
    }

    @Test
    void unknownClausesAreRefusedWhenARubricIsSaved() {
        CriterionCheck check = catalog.find("sql_required_clauses").orElseThrow();

        assertThat(check.paramProblems(Map.of("required_clauses", List.of("GROUP BY", "FOO"))))
                .containsKey("required_clauses");
        assertThat(check.paramProblems(Map.of("required_clauses", List.of("group  by", "join")))).isEmpty();
    }

    @Test
    void theReportOfARubricWithSqlCriteriaScoresTheBlock() {
        List<RubricDocument.Item> items = List.of(
                new RubricDocument.Item("sql_no_select_star", true, Importance.MEDIUM, null,
                        defaults(catalog.find("sql_no_select_star").orElseThrow(), Map.of())),
                new RubricDocument.Item("sql_explicit_joins", true, Importance.MEDIUM, null, Map.of()));

        CriteriaReport report = new CriteriaEvaluator(catalog).evaluate(CoverageFixtures.sql(), ProgrammingLanguage.SQL,
                new RubricDocument.Criteria(50, PendingPolicy.HOLD, items, 2));

        assertThat(report.results()).extracting(result -> result.status())
                .containsOnly(CriterionStatus.COMPLETED);
        assertThat(report.score()).isEqualByComparingTo("0");
    }

    private CriterionOutcome run(String id, List<SourceFile> files, Map<String, Object> overrides) {
        CriterionCheck check = catalog.find(id).orElseThrow();
        return check.evaluate(new CheckInput(ProgrammingLanguage.SQL, files, defaults(check, overrides)));
    }

    private static Map<String, Object> defaults(CriterionCheck check, Map<String, Object> overrides) {
        Map<String, Object> params = new LinkedHashMap<>();
        for (ParamSpec spec : check.descriptor().params()) {
            params.put(spec.id(), spec.defaultValue());
        }
        params.putAll(overrides);
        return params;
    }

    private static List<SourceFile> sql(String script) {
        return List.of(file("answer.sql", script));
    }

    private static List<String> summary(CriterionOutcome outcome) {
        return outcome.evidence().stream().map(evidence -> evidence.file() + ":" + evidence.line() + " "
                + evidence.rule() + " " + evidence.message()).toList();
    }

    private static SourceFile file(String path, String content) {
        return SourceFile.builder().path(path).content(content).build();
    }
}
