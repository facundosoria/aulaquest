package ar.edu.utn.frc.tup.p4.sql.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyParser;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyValidator;
import ar.edu.utn.frc.tup.p4.inline.domain.InvalidAnswerKeyException;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlCompareSpec;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKeyParser;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKind;
import ar.edu.utn.frc.tup.p4.sql.engine.H2SqlEngine;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlExecutionGuard;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

class SqlKeyTest {

    private SqlExecutionGuard guard;

    private LegacySqlKeyReadiness readiness;

    @BeforeEach
    void setUp() {
        SqlProperties properties = SqlTestProperties.enabled();
        guard = new SqlExecutionGuard(properties, SqlTestProperties.noRegistry());
        readiness = new LegacySqlKeyReadiness(new H2SqlEngine(guard, properties), properties);
    }

    @AfterEach
    void tearDown() {
        guard.shutdown();
    }

    private static String key(String kindAndBody) {
        return "schema_version: 1\ntype: SQL_QUERY\n" + kindAndBody;
    }

    private static final String VALID = key("""
            kind: QUERY
            schema: "CREATE TABLE t (a INT, b VARCHAR(10))"
            datasets:
              - { id: visible, seed: "INSERT INTO t VALUES (1, 'x'), (2, 'y')" }
              - { id: hidden-1, seed: "INSERT INTO t VALUES (3, 'z')" }
            reference: "SELECT a, b FROM t"
            """);

    @Test
    void parsesTheThreeExampleExercises() {
        AnswerKey query = SqlFixtures.key(SqlFixtures.QUERY_JOIN);
        AnswerKey data = SqlFixtures.key(SqlFixtures.DML_UPDATE);
        AnswerKey definition = SqlFixtures.key(SqlFixtures.DDL_CREATE_TABLE);

        assertThat(query.type()).isEqualTo(ChallengeType.SQL_QUERY);
        assertThat(query.scoringMode()).isEqualTo(ScoringMode.PROPORTIONAL);
        assertThat(query.source()).isEqualTo(SqlKeyParser.STARTER_PATH);
        assertThat(query.sql().kind()).isEqualTo(SqlKind.QUERY);
        assertThat(query.sql().datasets()).extracting("id").containsExactly("visible", "hidden-1", "hidden-2");
        assertThat(query.sql().visibleDataset().id()).isEqualTo("visible");
        assertThat(query.sql().compare().ordered()).isTrue();
        assertThat(data.sql().kind()).isEqualTo(SqlKind.DML);
        assertThat(data.sql().verifyQuery()).startsWith("SELECT id");
        assertThat(data.sql().compare().columnNames()).isEqualTo(SqlCompareSpec.ColumnNames.IGNORE);
        assertThat(data.sql().compare().numericTolerance()).isEqualByComparingTo(new BigDecimal("0.01"));
        assertThat(definition.sql().kind()).isEqualTo(SqlKind.DDL);
        for (AnswerKey key : List.of(query, data, definition)) {
            assertThat(AnswerKeyValidator.validate(key, ChallengeType.SQL_QUERY, null)).isEmpty();
        }
    }

    @Test
    void aKeyWithoutSourceKeepsTheStarterPathAndADeclaredOneKeepsItsPath() {
        AnswerKey inline = AnswerKeyParser.parse(VALID);
        AnswerKey declared = AnswerKeyParser.parse(key("""
                source: queries/solution.sql
                kind: QUERY
                schema: "CREATE TABLE t (a INT)"
                datasets:
                  - { id: visible, seed: "INSERT INTO t VALUES (1)" }
                reference: "SELECT a FROM t"
                """));

        assertThat(inline.source()).isEqualTo(SqlKeyParser.STARTER_PATH);
        assertThat(declared.source()).isEqualTo("queries/solution.sql");
    }

    @Test
    void theCompareSectionIsOptionalAndDefaultsToUnorderedExactRows() {
        AnswerKey key = AnswerKeyParser.parse(VALID);

        assertThat(key.sql().compare()).isEqualTo(SqlCompareSpec.defaults());
        assertThat(key.scoringMode()).isEqualTo(ScoringMode.ALL_OR_NOTHING);
        assertThat(AnswerKeyValidator.validate(key, ChallengeType.SQL_QUERY, null)).isEmpty();
    }

    @Test
    void reportsEveryShapeProblemAtOnce() {
        assertThatThrownBy(() -> AnswerKeyParser.parse(key("""
                kind: SOMETHING
                datasets: nope
                compare: { column_names: LOUD, numeric_tolerance: many }
                """))).isInstanceOfSatisfying(InvalidAnswerKeyException.class, invalid -> assertThat(
                invalid.getProblems()).anyMatch(p -> p.contains("kind has an unknown value"))
                .anyMatch(p -> p.contains("datasets must be a list"))
                .anyMatch(p -> p.contains("column_names"))
                .anyMatch(p -> p.contains("numeric_tolerance")));
    }

    @Test
    void validatesTheContentOfTheKey() {
        String broken = key("""
                kind: DML
                schema: "CREATE ALIAS X AS 'int f() { return 1; }'"
                datasets:
                  - { id: "a b", seed: "SELECT 1" }
                  - { id: "a b", seed: "" }
                reference: "DROP SCHEMA x"
                compare: { numeric_tolerance: -1 }
                """);

        List<String> problems = AnswerKeyValidator.validate(AnswerKeyParser.parse(broken), ChallengeType.SQL_QUERY,
                null);

        assertThat(problems).anyMatch(p -> p.startsWith("schema:"))
                .anyMatch(p -> p.contains("every dataset needs a unique id"))
                .anyMatch(p -> p.startsWith("dataset a b seed:"))
                .anyMatch(p -> p.startsWith("reference:"))
                .anyMatch(p -> p.contains("verify_query is required for DML"))
                .anyMatch(p -> p.contains("can not be negative"));
    }

    @Test
    void limitsTheNumberOfDatasetsAndTheSizeOfTheSchema() {
        StringBuilder datasets = new StringBuilder();
        for (int index = 0; index < 6; index++) {
            datasets.append("  - { id: d").append(index).append(", seed: \"\" }\n");
        }
        String tooMany = key("kind: QUERY\nschema: \"CREATE TABLE t (a INT)\"\ndatasets:\n" + datasets
                + "reference: \"SELECT 1\"\n");
        String bigSchema = key("kind: QUERY\nschema: \"CREATE TABLE t (a INT);" + " ".repeat(20_001)
                + "\"\ndatasets:\n  - { id: v, seed: \"\" }\nreference: \"SELECT 1\"\n");

        assertThat(AnswerKeyValidator.validate(AnswerKeyParser.parse(tooMany), ChallengeType.SQL_QUERY, null))
                .anyMatch(p -> p.contains("between 1 and 5"));
        assertThat(AnswerKeyValidator.validate(AnswerKeyParser.parse(bigSchema), ChallengeType.SQL_QUERY, null))
                .anyMatch(p -> p.contains("schema is longer than"));
    }

    @Test
    void aKeyOfAnotherTypeIsRejected() {
        assertThat(AnswerKeyValidator.validate(AnswerKeyParser.parse(VALID), ChallengeType.BUG_HUNTING, "a\nb"))
                .anyMatch(p -> p.contains("type must be BUG_HUNTING"));
    }

    @Test
    void theExampleExercisesAreReady() {
        for (String exercise : List.of(SqlFixtures.QUERY_JOIN, SqlFixtures.DML_UPDATE, SqlFixtures.DDL_CREATE_TABLE)) {
            assertThat(readiness.problems(SqlFixtures.key(exercise))).as(exercise).isEmpty();
        }
    }

    @Test
    void aReferenceThatFailsOnADatasetIsNotReady() {
        AnswerKey key = AnswerKeyParser.parse(key("""
                kind: QUERY
                schema: "CREATE TABLE t (a INT)"
                datasets:
                  - { id: visible, seed: "INSERT INTO t VALUES (1)" }
                  - { id: hidden-1, seed: "INSERT INTO t VALUES (2)" }
                reference: "SELECT b FROM t"
                """));

        assertThat(readiness.problems(key)).hasSize(2).allMatch(p -> p.contains("the reference fails"))
                .anyMatch(p -> p.startsWith("dataset visible:")).anyMatch(p -> p.contains("not found"));
    }

    @Test
    void aReferenceThatReturnsNothingEverywhereIsNotReady() {
        AnswerKey key = AnswerKeyParser.parse(key("""
                kind: QUERY
                schema: "CREATE TABLE t (a INT)"
                datasets:
                  - { id: visible, seed: "INSERT INTO t VALUES (1)" }
                reference: "SELECT a FROM t WHERE a > 100"
                """));

        assertThat(readiness.problems(key)).singleElement().asString().contains("no rows on any dataset");
    }

    @Test
    void aReferenceThatReturnsNothingOnOneDatasetIsStillReady() {
        AnswerKey key = AnswerKeyParser.parse(key("""
                kind: QUERY
                schema: "CREATE TABLE t (a INT)"
                datasets:
                  - { id: visible, seed: "INSERT INTO t VALUES (1)" }
                  - { id: hidden-1, seed: "INSERT INTO t VALUES (500)" }
                reference: "SELECT a FROM t WHERE a > 100"
                """));

        assertThat(readiness.problems(key)).isEmpty();
    }

    @Test
    void aReferenceWithTooManyRowsIsNotReady() {
        AnswerKey key = AnswerKeyParser.parse(key("""
                kind: QUERY
                schema: "CREATE TABLE t (a INT)"
                datasets:
                  - { id: visible, seed: "INSERT INTO t SELECT X FROM SYSTEM_RANGE(1, 1500)" }
                reference: "SELECT a FROM t"
                """));

        assertThat(readiness.problems(key)).singleElement().asString().contains("more than 1000 rows");
    }

    @Test
    void rememberedAnswersAreReusedForTheSameKey() {
        AnswerKey key = SqlFixtures.key(SqlFixtures.QUERY_JOIN);

        assertThat(readiness.problems(key)).isSameAs(readiness.problems(key));
        assertThat(readiness.appliesTo(ChallengeType.SQL_QUERY)).isTrue();
        assertThat(readiness.appliesTo(ChallengeType.BUG_HUNTING)).isFalse();
    }
}
