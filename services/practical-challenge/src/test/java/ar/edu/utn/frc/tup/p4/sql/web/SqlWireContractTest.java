package ar.edu.utn.frc.tup.p4.sql.web;

import ar.edu.utn.frc.tup.p4.sql.domain.SqlComparison;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerPayload;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlDatasetFeedback;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlError;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlErrorCode;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlFeedbackReason;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlKind;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlPosition;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlPreview;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlResultComparator;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTable;
import ar.edu.utn.frc.tup.p4.sql.domain.SqlTableView;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunResponse;
import ar.edu.utn.frc.tup.p4.sql.web.dto.SqlRunScriptRequest;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Pins the exact snake_case keys of the SQL challenge bodies, requests and answers. */
class SqlWireContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Instant NOW = Instant.parse("2026-10-22T12:00:00Z");

    private static List<String> keys(Object value) {
        List<String> names = new ArrayList<>();
        JSON.readTree(JSON.writeValueAsString(value)).propertyNames().forEach(names::add);
        return names;
    }

    private static void assertSnakeCaseEverywhere(JsonNode node) {
        if (node.isObject()) {
            node.propertyNames().forEach(name -> {
                assertThat(name).as("key %s", name).matches("[a-z]+(_[a-z]+)*");
                assertSnakeCaseEverywhere(node.get(name));
            });
        } else if (node.isArray() && !node.isEmpty() && node.get(0).isObject()) {
            node.forEach(SqlWireContractTest::assertSnakeCaseEverywhere);
        }
    }

    private static SqlTable table() {
        return new SqlTable(List.of("a", "b"), List.of(List.of(new BigDecimal("1"), "x")), false);
    }

    @Test
    void theExerciseExposesOnlySnakeCaseKeys() {
        SqlAttemptViewResponse view = new SqlAttemptViewResponse("a", "c", "t", "s", SqlKind.DML, "ddl",
                new SqlAttemptViewResponse.VisibleDataset("visible", "seed"), List.of(), "starter", "sql", 1, NOW, "IN_PROGRESS",
                NOW, NOW, new SqlAttemptViewResponse.Limits(10_000, 200, 3000, 30));

        assertThat(keys(view)).containsExactlyInAnyOrder("attempt_id", "challenge_id", "title", "statement", "kind",
                "schema", "visible_dataset", "visible_tables", "starter", "sql", "revision", "saved_at", "status", "deadline",
                "submitted_at", "limits");
        assertThat(keys(view.visibleDataset())).containsExactlyInAnyOrder("id", "seed");
        assertThat(keys(view.limits())).containsExactlyInAnyOrder("max_script_chars", "max_run_rows",
                "run_timeout_ms", "runs_per_minute");
        assertSnakeCaseEverywhere(JSON.readTree(JSON.writeValueAsString(view)));
    }

    @Test
    void theExerciseOfAnAttemptAnsweredInGitExposesOnlySnakeCaseKeysAndNoScript() {
        ar.edu.utn.frc.tup.p4.sql.web.dto.SqlGitAttemptViewResponse view =
                new ar.edu.utn.frc.tup.p4.sql.web.dto.SqlGitAttemptViewResponse("a", "c", "t", "s", SqlKind.QUERY,
                        "ddl", new SqlAttemptViewResponse.VisibleDataset("visible", "seed"), List.of(), "starter",
                        "solution.sql", "GIT", "IN_PROGRESS", NOW, NOW,
                        new SqlAttemptViewResponse.Limits(10_000, 200, 3000, 30), "h2-2.4.240-mssql-v1");

        assertThat(keys(view)).containsExactlyInAnyOrder("attempt_id", "challenge_id", "title", "statement", "kind",
                "schema", "visible_dataset", "visible_tables", "starter", "answer_path", "answer_source", "status",
                "deadline", "submitted_at", "limits", "engine_version");
        assertSnakeCaseEverywhere(JSON.readTree(JSON.writeValueAsString(view)));
    }

    @Test
    void aTrialRunExposesOnlySnakeCaseKeys() {
        SqlRunResponse ok = new SqlRunResponse("OK", List.of("a"), List.of(List.of("x")), 1, false, 4, null);
        SqlRunResponse failed = new SqlRunResponse("ERROR", null, null, null, null, 4,
                SqlRunResponse.RunError.of("TIMEOUT", "too long", SqlError.of(SqlErrorCode.TIMEOUT)));

        assertThat(keys(ok)).containsExactlyInAnyOrder("status", "columns", "rows", "row_count", "truncated",
                "duration_ms");
        assertThat(keys(failed)).containsExactlyInAnyOrder("status", "duration_ms", "error");
        assertThat(keys(failed.error())).containsExactlyInAnyOrder("kind", "code", "message", "params");
    }

    @Test
    void theVisibleTablesHaveTheExactShapeOfTheContract() {
        SqlTableView employee = new SqlTableView("employee", List.of(
                new SqlTableView.Column("id", "INT", true, false, null),
                new SqlTableView.Column("department_id", "INT", false, true,
                        new SqlTableView.Reference("department", "id"))),
                List.of(List.of(new BigDecimal("1"), new BigDecimal("1500.00"))), 5, false);

        JsonNode wire = JSON.readTree(JSON.writeValueAsString(employee));

        assertThat(wire.propertyNames()).containsExactly("name", "columns", "rows", "row_count", "truncated");
        JsonNode id = wire.get("columns").get(0);
        assertThat(id.propertyNames()).containsExactly("name", "type", "primary_key", "nullable", "references");
        assertThat(id.get("references").isNull()).isTrue();
        assertThat(id.get("primary_key").asBoolean()).isTrue();
        assertThat(id.get("nullable").asBoolean()).isFalse();
        JsonNode department = wire.get("columns").get(1);
        assertThat(department.get("references").propertyNames()).containsExactly("table", "column");
        assertThat(department.get("references").get("table").asString()).isEqualTo("department");
        assertThat(wire.get("rows").get(0).get(1).decimalValue()).isEqualByComparingTo("1500.00");
        assertThat(wire.get("row_count").asInt()).isEqualTo(5);
        assertThat(wire.get("truncated").asBoolean()).isFalse();
        assertSnakeCaseEverywhere(wire);
    }

    @Test
    void aScriptErrorCarriesItsCodeParamsAndPositionAsInTheContract() {
        SqlRunResponse failed = new SqlRunResponse("ERROR", null, null, null, null, 4,
                SqlRunResponse.RunError.of("SCRIPT_ERROR", "Column \"salry\" not found", new SqlError(
                        SqlErrorCode.COLUMN_NOT_FOUND, Map.of("name", "salry", "suggestion", "salary"),
                        new SqlPosition(2, 8))));

        JsonNode error = JSON.readTree(JSON.writeValueAsString(failed)).get("error");

        assertThat(error.propertyNames()).containsExactly("kind", "code", "message", "params", "position");
        assertThat(error.get("code").asString()).isEqualTo("COLUMN_NOT_FOUND");
        assertThat(error.get("params").get("name").asString()).isEqualTo("salry");
        assertThat(error.get("params").get("suggestion").asString()).isEqualTo("salary");
        assertThat(error.get("position").propertyNames()).containsExactly("line", "column");
        assertThat(error.get("position").get("line").asInt()).isEqualTo(2);
        assertThat(error.get("position").get("column").asInt()).isEqualTo(8);
    }

    @Test
    void theRunRequestRoundTrips() {
        String wire = JSON.writeValueAsString(new SqlRunScriptRequest("SELECT 1"));

        assertThat(JSON.readTree(wire).propertyNames()).containsExactly("sql");
        assertThat(JSON.readValue(wire, SqlRunScriptRequest.class)).isEqualTo(new SqlRunScriptRequest("SELECT 1"));
    }

    @Test
    void theInlineAnswerCarriesTheScriptUnderSql() {
        InlineAnswerRequest request = new InlineAnswerRequest(3, List.of(new LineRange(1, 2)), Map.of("a", "b"),
                "SELECT 1");
        String wire = JSON.writeValueAsString(request);

        assertThat(JSON.readTree(wire).propertyNames()).containsExactlyInAnyOrder("revision", "bug_ranges", "blanks",
                "sql");
        assertThat(JSON.readValue(wire, InlineAnswerRequest.class)).isEqualTo(request);
        assertThat(keys(new InlineAnswerPayload(List.of(), Map.of(), "SELECT 1")))
                .containsExactlyInAnyOrder("bug_ranges", "blanks", "sql");
        assertThat(keys(InlineAnswerPayload.empty())).containsExactlyInAnyOrder("bug_ranges", "blanks");
    }

    @Test
    void theResultCarriesTheFeedbackOfEachDatasetInSnakeCase() {
        SqlDatasetFeedback visible = SqlDatasetFeedback.differs("differs", SqlComparison.differs("x",
                SqlFeedbackReason.ROW_COUNT_DIFFERS, Map.of("expected_rows", 3, "actual_rows", 4)), table(), table());
        InlineResultResponse result = new InlineResultResponse("a", "GRADED", new BigDecimal("50.00"), NOW, List.of(
                new InlineResultResponse.InlineItemResult("visible", false, visible),
                new InlineResultResponse.InlineItemResult("hidden-1", true, SqlDatasetFeedback.match()),
                new InlineResultResponse.InlineItemResult("bugs", true)));
        JsonNode wire = JSON.readTree(JSON.writeValueAsString(result));

        assertThat(wire.get("items").get(0).propertyNames())
                .containsExactlyInAnyOrder("item_id", "correct", "feedback");
        assertThat(wire.get("items").get(0).get("feedback").propertyNames())
                .containsExactlyInAnyOrder("verdict", "message", "expected", "actual", "reason", "params");
        assertThat(wire.get("items").get(0).get("feedback").get("expected").propertyNames())
                .containsExactlyInAnyOrder("columns", "rows", "total_rows", "truncated");
        assertThat(wire.get("items").get(1).get("feedback").propertyNames())
                .containsExactly("verdict", "reason", "params");
        assertThat(wire.get("items").get(2).propertyNames()).containsExactlyInAnyOrder("item_id", "correct");
        assertSnakeCaseEverywhere(wire);
    }

    @Test
    void theReasonAndItsParamsAreInSnakeCaseAndAScriptErrorNestsTheErrorCode() {
        SqlDatasetFeedback differs = SqlDatasetFeedback.differs("differs", SqlComparison.differs("x",
                SqlFeedbackReason.COLUMN_NAMES_DIFFER, Map.of("expected_columns", List.of("a"),
                        "actual_columns", List.of("b"))), table(), table());
        SqlDatasetFeedback failed = SqlDatasetFeedback.scriptError("Column \"salry\" not found", new SqlError(
                SqlErrorCode.COLUMN_NOT_FOUND, Map.of("name", "salry", "suggestion", "salary"), new SqlPosition(1, 8)));

        JsonNode differsWire = JSON.readTree(JSON.writeValueAsString(differs));
        JsonNode failedWire = JSON.readTree(JSON.writeValueAsString(failed));

        assertThat(differsWire.get("reason").asString()).isEqualTo("COLUMN_NAMES_DIFFER");
        assertThat(differsWire.get("params").propertyNames()).containsExactlyInAnyOrder("expected_columns",
                "actual_columns");
        assertThat(failedWire.get("reason").asString()).isEqualTo("SCRIPT_ERROR");
        assertThat(failedWire.get("params").propertyNames()).containsExactly("code", "params");
        assertThat(failedWire.get("params").get("code").asString()).isEqualTo("COLUMN_NOT_FOUND");
        assertThat(failedWire.get("params").get("params").get("suggestion").asString()).isEqualTo("salary");
        assertSnakeCaseEverywhere(differsWire);
        assertSnakeCaseEverywhere(failedWire);
    }

    @Test
    void aFeedbackStoredBeforeTheReasonExistedStillReadsWithTheReasonItsVerdictImplies() {
        SqlDatasetFeedback old = JSON.readValue("{\"verdict\":\"DIFFERS\",\"message\":\"m\"}", SqlDatasetFeedback.class);

        assertThat(old.reason()).isEqualTo(SqlFeedbackReason.VALUES_DIFFER);
        assertThat(old.params()).isEmpty();
    }

    @Test
    void aPreviewIsCutToTwentyRowsAndTwentyColumns() {
        List<String> columns = new ArrayList<>();
        List<Object> row = new ArrayList<>();
        for (int index = 0; index < 25; index++) {
            columns.add("c" + index);
            row.add(index);
        }
        List<List<Object>> rows = new ArrayList<>();
        for (int index = 0; index < 30; index++) {
            rows.add(row);
        }

        SqlPreview preview = SqlPreview.of(new SqlTable(columns, rows, false));

        assertThat(preview.columns()).hasSize(20);
        assertThat(preview.rows()).hasSize(20);
        assertThat(preview.rows().get(0)).hasSize(20);
        assertThat(preview.totalRows()).isEqualTo(30);
        assertThat(preview.truncated()).isTrue();
        assertThat(SqlPreview.of(table()).truncated()).isFalse();
    }
}
