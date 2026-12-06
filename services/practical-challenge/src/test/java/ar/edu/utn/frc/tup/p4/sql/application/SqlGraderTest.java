package ar.edu.utn.frc.tup.p4.sql.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlAnswerKey;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlError;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlErrorCode;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlFeedbackReason;
import ar.edu.utn.frc.tup.p4.sql.engine.H2SqlEngine;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlEngine;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlExecutionGuard;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlFailure;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlProperties;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlRunResult;
import ar.edu.utn.frc.tup.p4.sql.engine.SqlTestProperties;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

class LegacySqlGraderTest {

    private SqlExecutionGuard guard;

    private LegacySqlGrader grader;

    @BeforeEach
    void setUp() {
        SqlProperties properties = SqlTestProperties.enabled();
        guard = new SqlExecutionGuard(properties, SqlTestProperties.noRegistry());
        grader = new LegacySqlGrader(new H2SqlEngine(guard, properties), properties);
    }

    @AfterEach
    void tearDown() {
        guard.shutdown();
    }

    private static SqlAnswerKey sql(String exercise) {
        return SqlFixtures.key(exercise).sql();
    }

    private static List<Boolean> verdicts(List<LegacySqlGrader.Item> items) {
        return items.stream().map(LegacySqlGrader.Item::correct).toList();
    }

    @Test
    void theReferenceSolutionPassesEveryDatasetOfTheThreeExercises() {
        for (String exercise : List.of(SqlFixtures.QUERY_JOIN, SqlFixtures.DML_UPDATE, SqlFixtures.DDL_CREATE_TABLE)) {
            SqlAnswerKey key = sql(exercise);

            List<LegacySqlGrader.Item> items = grader.grade(key, key.reference());

            assertThat(items).as(exercise).extracting(LegacySqlGrader.Item::datasetId)
                    .containsExactlyElementsOf(key.datasets().stream().map(d -> d.id()).toList());
            assertThat(verdicts(items)).as(exercise).containsOnly(true);
            assertThat(items).extracting(item -> item.feedback().verdict())
                    .containsOnly(SqlDatasetFeedback.Verdict.MATCH);
        }
    }

    @Test
    void aDifferentButEquivalentQueryAlsoPasses() {
        List<LegacySqlGrader.Item> items = grader.grade(sql(SqlFixtures.QUERY_JOIN),
                "select e.[name] as [Employee], d.[name] as [Department] from dbo.employee as e, dbo.department as d"
                        + " where d.id = e.department_id and e.salary > 1200 order by e.salary desc, e.[name] asc");

        assertThat(verdicts(items)).containsOnly(true);
    }

    @Test
    void aWrongResultShowsExpectedAndObtainedOnTheVisibleDatasetOnly() {
        List<LegacySqlGrader.Item> items = grader.grade(sql(SqlFixtures.QUERY_JOIN),
                "SELECT e.name AS employee, d.name AS department FROM employee e"
                        + " INNER JOIN department d ON d.id = e.department_id WHERE e.salary >= 1200"
                        + " ORDER BY e.salary DESC, e.name");

        assertThat(verdicts(items)).containsExactly(false, false, true);
        SqlDatasetFeedback visible = items.get(0).feedback();
        assertThat(visible.verdict()).isEqualTo(SqlDatasetFeedback.Verdict.DIFFERS);
        assertThat(visible.expected().rows()).containsExactly(List.of("Carla", "HR"), List.of("Elena", "Sales"),
                List.of("Ana", "IT"));
        assertThat(visible.actual().rows()).hasSize(4);
        assertThat(visible.expected().columns()).containsExactly("employee", "department");
        SqlDatasetFeedback hidden = items.get(1).feedback();
        assertThat(hidden.verdict()).isEqualTo(SqlDatasetFeedback.Verdict.DIFFERS);
        assertThat(hidden.expected()).isNull();
        assertThat(hidden.actual()).isNull();
        assertThat(hidden.message()).doesNotContain("Gala", "Fede", "Juan");
    }

    private static final String JOIN_HEAD = "SELECT e.name AS employee, d.name AS department FROM employee e"
            + " INNER JOIN department d ON d.id = e.department_id ";

    private List<LegacySqlGrader.Item> gradeJoin(String script) {
        return grader.grade(sql(SqlFixtures.QUERY_JOIN), script);
    }

    // A hidden dataset only ever says MATCH, HIDDEN_DIFFERS or HIDDEN_ERROR, with no params and no data.
    private static void assertHiddenSaysNothing(List<LegacySqlGrader.Item> items) {
        for (LegacySqlGrader.Item item : items.subList(1, items.size())) {
            SqlDatasetFeedback feedback = item.feedback();
            assertThat(feedback.reason()).isIn(SqlFeedbackReason.MATCH, SqlFeedbackReason.HIDDEN_DIFFERS,
                    SqlFeedbackReason.HIDDEN_ERROR);
            assertThat(feedback.params()).isEmpty();
            assertThat(feedback.expected()).isNull();
            assertThat(feedback.actual()).isNull();
            assertThat(String.valueOf(feedback.message())).doesNotContainPattern("\\d+ rows?|\\d+ columns?");
        }
    }

    @Test
    void aDifferentNumberOfRowsIsReportedWithTheCountsOnlyOnTheVisibleDataset() {
        List<LegacySqlGrader.Item> items = gradeJoin(JOIN_HEAD + "WHERE e.salary >= 1200 ORDER BY e.salary DESC, e.name");

        assertThat(items.get(0).feedback().reason()).isEqualTo(SqlFeedbackReason.ROW_COUNT_DIFFERS);
        assertThat(items.get(0).feedback().params()).isEqualTo(Map.of("expected_rows", 3, "actual_rows", 4));
        assertThat(items.get(1).feedback().reason()).isEqualTo(SqlFeedbackReason.HIDDEN_DIFFERS);
        assertHiddenSaysNothing(items);
    }

    @Test
    void aDifferentNumberOfColumnsIsReported() {
        List<LegacySqlGrader.Item> items = gradeJoin("SELECT e.name AS employee FROM employee e WHERE e.salary > 1200");

        assertThat(items.get(0).feedback().reason()).isEqualTo(SqlFeedbackReason.COLUMN_COUNT_DIFFERS);
        assertThat(items.get(0).feedback().params()).isEqualTo(Map.of("expected", 2, "actual", 1));
        assertHiddenSaysNothing(items);
    }

    @Test
    void differentColumnNamesAreReportedWithBothLists() {
        List<LegacySqlGrader.Item> items = gradeJoin("SELECT e.name, d.name FROM employee e INNER JOIN department d"
                + " ON d.id = e.department_id WHERE e.salary > 1200 ORDER BY e.salary DESC, e.name");

        assertThat(items.get(0).feedback().reason()).isEqualTo(SqlFeedbackReason.COLUMN_NAMES_DIFFER);
        assertThat(items.get(0).feedback().params()).isEqualTo(Map.of("expected_columns",
                List.of("employee", "department"), "actual_columns", List.of("name", "name")));
        assertHiddenSaysNothing(items);
    }

    @Test
    void differentValuesAreReportedWithoutCounts() {
        List<LegacySqlGrader.Item> items = gradeJoin("SELECT UPPER(e.name) AS employee, d.name AS department"
                + " FROM employee e INNER JOIN department d ON d.id = e.department_id WHERE e.salary > 1200"
                + " ORDER BY e.salary DESC, e.name");

        assertThat(items.get(0).feedback().reason()).isEqualTo(SqlFeedbackReason.VALUES_DIFFER);
        assertThat(items.get(0).feedback().params()).isEmpty();
        assertHiddenSaysNothing(items);
    }

    @Test
    void theRightRowsInTheWrongOrderAreAnOrderProblemOnAnOrderedExercise() {
        List<LegacySqlGrader.Item> items = gradeJoin(JOIN_HEAD + "WHERE e.salary > 1200 ORDER BY e.name");

        assertThat(items.get(0).feedback().reason()).isEqualTo(SqlFeedbackReason.ORDER_DIFFERS);
        assertThat(items.get(0).feedback().params()).isEmpty();
        assertHiddenSaysNothing(items);
    }

    @Test
    void aScriptErrorCarriesItsCodeAndParamsAndAHiddenDatasetOnlySaysItFailed() {
        List<LegacySqlGrader.Item> items = gradeJoin("SELECT * FROM employe");

        SqlDatasetFeedback visible = items.get(0).feedback();
        assertThat(visible.reason()).isEqualTo(SqlFeedbackReason.SCRIPT_ERROR);
        assertThat(visible.params()).containsEntry("code", "TABLE_NOT_FOUND");
        assertThat(visible.params().get("params")).isEqualTo(Map.of("name", "employe", "suggestion", "employee"));
        assertThat(items.get(1).feedback().reason()).isEqualTo(SqlFeedbackReason.HIDDEN_ERROR);
        assertHiddenSaysNothing(items);
    }

    @Test
    void aScriptTheEngineDoesNotRunSaysWhichFormInTheFeedback() {
        List<LegacySqlGrader.Item> items = gradeJoin("SELECT * FROM employee a FULL JOIN department b ON 1 = 1");

        assertThat(items.get(0).feedback().reason()).isEqualTo(SqlFeedbackReason.SCRIPT_ERROR);
        assertThat(items.get(0).feedback().params()).containsEntry("code", "UNSUPPORTED_SYNTAX");
        assertThat(items.get(0).feedback().params().get("params")).isEqualTo(Map.of("construct", "FULL_JOIN"));
        assertHiddenSaysNothing(items);
    }

    @Test
    void aRejectedScriptIsAScriptErrorOnTheVisibleDatasetAndHiddenErrorOnTheRest() {
        LegacySqlGrader strict = new LegacySqlGrader(Mockito.mock(SqlEngine.class), SqlTestProperties.enabled());

        List<LegacySqlGrader.Item> items = strict.grade(sql(SqlFixtures.QUERY_JOIN), "DROP TABLE employee");

        assertThat(items.get(0).feedback().reason()).isEqualTo(SqlFeedbackReason.SCRIPT_ERROR);
        assertThat(items.get(0).feedback().params()).containsEntry("code", "STATEMENT_NOT_ALLOWED");
        assertThat(items.get(0).feedback().params().get("params"))
                .isEqualTo(Map.of("statement", "DROP TABLE", "kind", "QUERY"));
        assertHiddenSaysNothing(items);
    }

    @Test
    void aScriptThatLeavesNoRowsIsNoResult() {
        SqlEngine noRows = request -> SqlRunResult.failure(new SqlFailure(SqlFailure.Kind.SCRIPT_ERROR, "no rows",
                SqlError.of(SqlErrorCode.NO_RESULT)), 0);
        LegacySqlGrader grading = new LegacySqlGrader(noRows, SqlTestProperties.enabled());

        List<LegacySqlGrader.Item> items = grading.grade(sql(SqlFixtures.QUERY_JOIN), "SELECT 1");

        assertThat(items.get(0).feedback().reason()).isEqualTo(SqlFeedbackReason.NO_RESULT);
        assertThat(items.get(0).feedback().params()).isEmpty();
        assertHiddenSaysNothing(items);
    }

    @Test
    void theNamesOfTheColumnsAndTheOrderOfTheRowsCount() {
        SqlAnswerKey key = sql(SqlFixtures.QUERY_JOIN);

        assertThat(verdicts(grader.grade(key, "SELECT e.name, d.name FROM employee e INNER JOIN department d"
                + " ON d.id = e.department_id WHERE e.salary > 1200 ORDER BY e.salary DESC, e.name")))
                .containsOnly(false);
        assertThat(verdicts(grader.grade(key, "SELECT e.name AS employee, d.name AS department FROM employee e"
                + " INNER JOIN department d ON d.id = e.department_id WHERE e.salary > 1200 ORDER BY e.name")))
                .containsExactly(false, false, true);
    }

    @Test
    void aScriptThatFailsIsAnErrorWithASanitizedMessageOnlyOnTheVisibleDataset() {
        List<LegacySqlGrader.Item> items = grader.grade(sql(SqlFixtures.QUERY_JOIN), "SELECT * FROM nowhere");

        assertThat(verdicts(items)).containsOnly(false);
        assertThat(items.get(0).feedback().verdict()).isEqualTo(SqlDatasetFeedback.Verdict.ERROR);
        assertThat(items.get(0).feedback().message()).contains("not found").doesNotContain("\n", "at ar.edu");
        assertThat(items.get(1).feedback().message()).isEqualTo("The script failed on a hidden dataset");
    }

    @Test
    void aScriptRejectedByThePolicyIsNeverRun() {
        SqlEngine neverCalled = Mockito.mock(SqlEngine.class);
        LegacySqlGrader strict = new LegacySqlGrader(neverCalled, SqlTestProperties.enabled());

        List<LegacySqlGrader.Item> items = strict.grade(sql(SqlFixtures.QUERY_JOIN), "DROP TABLE employee");
        List<LegacySqlGrader.Item> empty = strict.grade(sql(SqlFixtures.QUERY_JOIN), "   ");

        assertThat(verdicts(items)).containsOnly(false);
        assertThat(items.get(0).feedback().message()).contains("not allowed");
        assertThat(empty.get(0).feedback().message()).isEqualTo("The script is empty");
        Mockito.verifyNoInteractions(neverCalled);
    }

    @Test
    void aDataExerciseIsComparedByTheStateTheScriptLeaves() {
        SqlAnswerKey key = sql(SqlFixtures.DML_UPDATE);

        assertThat(verdicts(grader.grade(key, "UPDATE e SET salary = salary * 1.1 FROM employee e")))
                .as("UPDATE ... FROM is not supported by the engine").containsOnly(false);
        assertThat(verdicts(grader.grade(key,
                "UPDATE employee SET salary = salary * 1.10 WHERE department_id IN"
                        + " (SELECT id FROM department WHERE name = 'IT')"))).containsOnly(true);
        assertThat(verdicts(grader.grade(key, "UPDATE employee SET salary = salary * 1.10"))).containsOnly(false);
        assertThat(verdicts(grader.grade(key, "UPDATE employee SET salary = salary + 100 WHERE department_id = 1")))
                .containsOnly(false);
    }

    @Test
    void theToleranceOfTheKeyAbsorbsRoundingDifferences() {
        SqlAnswerKey key = sql(SqlFixtures.DML_UPDATE);

        assertThat(verdicts(grader.grade(key, "UPDATE employee SET salary = ROUND(salary * 1.1, 1) WHERE"
                + " department_id = (SELECT id FROM department WHERE name = 'IT')"))).containsOnly(true);
        assertThat(key.compare().numericTolerance()).isEqualByComparingTo(new BigDecimal("0.01"));
    }

    @Test
    void aDefinitionExerciseIsComparedByTheStructureItCreates() {
        SqlAnswerKey key = sql(SqlFixtures.DDL_CREATE_TABLE);

        assertThat(verdicts(grader.grade(key, "CREATE TABLE [Project] ([Id] INT IDENTITY(1,1) PRIMARY KEY,"
                + " [Name] NVARCHAR(100) NOT NULL, [Budget] DECIMAL(12,2) DEFAULT 0, [Start_Date] DATE,"
                + " [Department_Id] INT, CONSTRAINT fk_p FOREIGN KEY ([Department_Id]) REFERENCES department(id))")))
                .containsOnly(true);
        List<LegacySqlGrader.Item> wrong = grader.grade(key, "CREATE TABLE project (id INT PRIMARY KEY, name NVARCHAR(100),"
                + " budget DECIMAL(12,2), start_date DATE, department_id INT)");
        assertThat(verdicts(wrong)).containsOnly(false);
        assertThat(wrong.get(0).feedback().expected().rows().get(1)).contains("NO");
        assertThat(grader.grade(key, "CREATE TABLE other (id INT)").get(0).feedback().actual().rows()).isEmpty();
    }

    @Test
    void aSlowScriptIsStoppedAndCountsAsWrongWithoutBlockingTheOthers() {
        SqlProperties fast = SqlTestProperties.withTimeout(400);
        SqlExecutionGuard fastGuard = new SqlExecutionGuard(fast, SqlTestProperties.noRegistry());
        try {
            LegacySqlGrader quick = new LegacySqlGrader(new H2SqlEngine(fastGuard, fast), fast);

            List<LegacySqlGrader.Item> items = quick.grade(sql(SqlFixtures.QUERY_JOIN),
                    "SELECT COUNT(*) AS employee, 1 AS department FROM employee a, employee b, employee c,"
                            + " employee d, employee e, employee f, employee g, employee h, employee i, employee j,"
                            + " employee k, employee l");

            assertThat(verdicts(items)).containsOnly(false);
            assertThat(items.get(0).feedback().message()).containsAnyOf("too long", "too much memory");
        } finally {
            fastGuard.shutdown();
        }
    }

    @Test
    void whenTheServiceIsBusyTheGradingIsRefusedInsteadOfGivingZero() {
        SqlEngine busy = request -> SqlRunResult.failure(SqlFailure.Kind.BUSY, "busy", 0);
        LegacySqlGrader refusing = new LegacySqlGrader(busy, SqlTestProperties.enabled());
        SqlAnswerKey key = sql(SqlFixtures.QUERY_JOIN);

        assertThatThrownBy(() -> refusing.grade(key, key.reference())).isInstanceOf(SqlUnavailableException.class);
    }

    @Test
    void aBrokenReferenceIsReportedAsAProblemOfTheExercise() {
        SqlAnswerKey key = sql(SqlFixtures.QUERY_JOIN);
        SqlAnswerKey broken = new SqlAnswerKey(key.kind(), key.schema(), key.datasets(),
                "SELECT * FROM nowhere", null, key.compare());

        List<LegacySqlGrader.Item> items = grader.grade(broken, key.reference());

        assertThat(verdicts(items)).containsOnly(false);
        assertThat(items.get(0).feedback().message()).contains("reference solution");
    }

    @Test
    void theTimeBudgetLeavesTheLastDatasetsUngraded() {
        SqlProperties tiny = new SqlProperties(true, 4, 16, 5000, 3000, 1, 300, 512, 200, 1000, 20_000, 1000, 30, 8,
                2);
        LegacySqlGrader hurried = new LegacySqlGrader(new H2SqlEngine(guard, tiny), tiny);
        SqlAnswerKey key = sql(SqlFixtures.QUERY_JOIN);

        List<LegacySqlGrader.Item> items = hurried.grade(key, key.reference());

        assertThat(items.get(items.size() - 1).feedback().message()).contains("ran out of time");
    }
}
