package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingWireResponseReaderTest {
    private static final String HASH = "b".repeat(64);
    private final GradingWireResponseReader reader = new GradingWireResponseReader();

    @Test
    void parsesThePeerNestedOutputWithTheExactWireHashRatherThanTheDomainHash() {
        var request = request();
        var body = receipt(request, "COMPLETED");
        body.putObject("output").put("schema_valid", true).put("raw_text", """
                {"criteria":[
                  {"criterion_id":"functional_correctness","score":50,"feedback":"Review the cases."},
                  {"criterion_id":"code_quality","score":70,"feedback":"Review the names."}],
                 "summary":"Revisit the requirements.","comments":[]}""");
        var outcome = read(request, 200, body.toString());
        assertThat(outcome).isInstanceOf(GradingInferencePort.Completed.class);
        assertThat(((GradingInferencePort.Completed) outcome).scores()).hasSize(2);
        assertThat(request.payloadHash()).isNotEqualTo(HASH);
    }

    private static final String CRITERIA_OUTPUT = """
            {"criteria":[
              {"criterion_id":"functional_correctness","score":50,"feedback":"Review the cases."},
              {"criterion_id":"code_quality","score":70,"feedback":"Review the names."}],
             "summary":"Revisit the requirements.","comments":[]}""";

    @Test
    void aReceiptTellsWhichCredentialGradedAndWhy() {
        var request = request();
        var body = receipt(request, "COMPLETED");
        body.putObject("output").put("schema_valid", true).put("raw_text", CRITERIA_OUTPUT);
        body.putObject("model").put("model_id", "qwen/qwen3.8-27b");
        body.putObject("credential").put("scope", "ORGANIZATION").put("fallback_reason", "TEACHER_KEY_REJECTED");

        var outcome = (GradingInferencePort.Completed) read(request, 200, body.toString());

        assertThat(outcome.credential()).isEqualTo(new GradingInferencePort.Credential("ORGANIZATION",
                "TEACHER_KEY_REJECTED", "qwen/qwen3.8-27b"));
    }

    @Test
    void aReceiptWithoutCredentialLeavesItEmpty() {
        var request = request();
        var body = receipt(request, "COMPLETED");
        body.putObject("output").put("schema_valid", true).put("raw_text", CRITERIA_OUTPUT);

        var outcome = (GradingInferencePort.Completed) read(request, 200, body.toString());

        assertThat(outcome.credential()).isNull();
        assertThat(outcome.scores()).hasSize(2);
    }

    @Test
    void aReceiptWithAnUnknownCredentialScopeLeavesItEmpty() {
        var request = request();
        var body = receipt(request, "COMPLETED");
        body.putObject("output").put("schema_valid", true).put("raw_text", CRITERIA_OUTPUT);
        body.putObject("credential").put("scope", "SOMETHING_ELSE");

        assertThat(((GradingInferencePort.Completed) read(request, 200, body.toString())).credential()).isNull();
    }

    @Test
    void pendingOrMissingOperationsNeverAuthorizeBlindRedispatch() {
        for (int status : List.of(202, 404, 409, 429, 503)) {
            assertThat(read(request(), status, "{}" )).isInstanceOf(GradingInferencePort.Unknown.class);
        }
        var request = request();
        for (String status : List.of("ACCEPTED", "WAITING", "DISPATCHED", "OUTCOME_UNKNOWN")) {
            assertThat(read(request, 200, receipt(request, status).toString()))
                    .isInstanceOf(GradingInferencePort.Unknown.class);
        }
    }

    @Test
    void anAcceptedOrRunningOperationIsMarkedSoItCanBePolledSoon() {
        assertThat(read(request(), 202, "{}")).isEqualTo(new GradingInferencePort.Unknown(true));
        var request = request();
        for (String status : List.of("ACCEPTED", "RUNNING", "WAITING", "DISPATCHED")) {
            assertThat(read(request, 200, receipt(request, status).toString()))
                    .isEqualTo(new GradingInferencePort.Unknown(true));
        }
    }

    @Test
    void aWaitingReceiptByPolicyCarriesItsReasonAndLimit() {
        var request = request();
        var body = receipt(request, "WAITING").put("waiting_reason", "FUNCTION_OFF")
                .put("ai_hold_until", "2026-11-09T12:00:00Z");
        assertThat(read(request, 200, body.toString())).isEqualTo(new GradingInferencePort.Unknown(true,
                "FUNCTION_OFF", java.time.Instant.parse("2026-11-09T12:00:00Z")));
    }

    @Test
    void aWaitingReceiptWithAnUnknownReasonOrNoValidLimitIsPlainPending() {
        var request = request();
        for (var body : List.of(
                receipt(request, "WAITING").put("waiting_reason", "SOMETHING_ELSE").put("ai_hold_until", "2026-11-09T12:00:00Z"),
                receipt(request, "WAITING").put("waiting_reason", "FUNCTION_OFF"),
                receipt(request, "WAITING").put("waiting_reason", "FUNCTION_OFF").put("ai_hold_until", "tomorrow"))) {
            assertThat(read(request, 200, body.toString())).isEqualTo(new GradingInferencePort.Unknown(true));
        }
    }

    @Test
    void everyOtherUncertainAnswerIsNotMarkedAsAcceptedAndKeepsTheSlowCadence() {
        for (int status : List.of(404, 409, 429, 500, 503)) {
            assertThat(read(request(), status, "{}")).isEqualTo(new GradingInferencePort.Unknown());
        }
        var request = request();
        assertThat(read(request, 200, receipt(request, "OUTCOME_UNKNOWN").toString()))
                .isEqualTo(new GradingInferencePort.Unknown());
    }

    @Test
    void onlyExplicitPredispatchErrorsPermitRetry() {
        for (String error : List.of("evaluator_disabled", "validation_error")) {
            assertThat(read(request(), 409, "{\"error\":\"" + error + "\"}"))
                    .isInstanceOf(GradingInferencePort.NotDispatched.class);
        }
    }

    @Test
    void aModelUnavailableAnswerIsNotDispatched() {
        assertThat(read(request(), 503, "{\"error\":\"model_unavailable\"}"))
                .isInstanceOf(GradingInferencePort.NotDispatched.class);
    }

    @Test
    void aCourseModeUnavailableAnswerIsNotDispatched() {
        assertThat(read(request(), 409, "{\"error\":\"course_mode_unavailable\"}"))
                .isInstanceOf(GradingInferencePort.NotDispatched.class);
    }

    @Test
    void anExhaustedBudgetIsAFailureNotARetry() {
        assertThat(read(request(), 503, "{\"error\":\"budget_exhausted\"}"))
                .isEqualTo(new GradingInferencePort.Failed(GradingWireResponseReader.BUDGET_EXHAUSTED));
        var request = request();
        var body = receipt(request, "FAILED");
        body.putObject("failure").put("reason", "BUDGET_EXHAUSTED");
        assertThat(read(request, 200, body.toString()))
                .isEqualTo(new GradingInferencePort.Failed(GradingWireResponseReader.BUDGET_EXHAUSTED));
    }

    @Test
    void aDocumentedSizeRefusalIsATerminalTooLargeFailureInsteadOfAnotherDispatch() {
        for (var answer : List.of(java.util.Map.entry(413, "payload_too_large"),
                java.util.Map.entry(422, "context_limit_exceeded"))) {
            assertThat(read(request(), answer.getKey(), "{\"error\":\"" + answer.getValue() + "\"}"))
                    .isEqualTo(new GradingInferencePort.Failed(GradingWireResponseReader.REQUEST_TOO_LARGE));
        }
    }

    @Test
    void terminalFailuresAndInvalidSchemasNeverBecomeGrades() {
        var request = request();
        var body = receipt(request, "COMPLETED");
        body.putObject("output").put("schema_valid", false).put("raw_text", "not json");
        assertThat(read(request, 200, body.toString())).isInstanceOf(GradingInferencePort.Failed.class);
        body = receipt(request, "FAILED");
        body.putObject("failure").put("reason", "OUTPUT_TRUNCATED");
        assertThat(((GradingInferencePort.Failed) read(request, 200, body.toString())).reason())
                .isEqualTo("OUTPUT_TRUNCATED");
        assertThat(read(request, 200, receipt(request, "CANCELLED").toString()))
                .isInstanceOf(GradingInferencePort.Failed.class);
    }

    @Test
    void wrongIdentityHashVersionAndMissingSchemaValidationFailClosed() {
        var request = request();
        for (String field : List.of("inference_id", "request_sha256", "contract_version")) {
            var body = receipt(request, "COMPLETED");
            body.put(field, "wrong");
            assertThatThrownBy(() -> read(request, 200, body.toString())).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> read(request, 200, receipt(request, "COMPLETED").toString()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> read(request, 200, "")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aRetriedAttemptIsReadUnderItsWireIdentityWhileTheOutputStaysBoundToTheLedgerIdentity() {
        var request = request();
        var wireId = GradingWireRequest.wireInferenceId(request.inferenceId(), 2);
        var body = receipt(request, "COMPLETED");
        body.put("inference_id", wireId.toString());
        body.putObject("output").put("schema_valid", true).put("raw_text", """
                {"criteria":[
                  {"criterion_id":"functional_correctness","score":50,"feedback":"Review the cases."},
                  {"criterion_id":"code_quality","score":70,"feedback":"Review the names."}],
                 "summary":"Revisit the requirements.","comments":[]}""");
        var response = new LlmInferenceTransport.Response(200, body.toString(), null);

        var outcome = reader.read(request, wireId, HASH, response);

        assertThat(outcome).isInstanceOf(GradingInferencePort.Completed.class);
        assertThat(((GradingInferencePort.Completed) outcome).inferenceId()).isEqualTo(request.inferenceId());
        // The receipt of another attempt, or the old identity, never counts for this one.
        assertThatThrownBy(() -> reader.read(request, HASH, response)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> reader.read(request, GradingWireRequest.wireInferenceId(request.inferenceId(), 3), HASH,
                response)).isInstanceOf(IllegalArgumentException.class);
    }

    private static tools.jackson.databind.node.ObjectNode schemaInvalidReceipt(GradingInferenceRequest request,
            String rawText) {
        var body = receipt(request, "FAILED");
        body.putObject("failure").put("reason", "SCHEMA_INVALID");
        var output = body.putObject("output").put("schema_valid", false).put("raw_text", rawText);
        output.putArray("schema_errors").addObject().put("path", "/criteria/0/score").put("message", "must be integer");
        body.putObject("credential").put("scope", "ORGANIZATION").put("fallback_reason", "NO_TEACHER_KEY");
        return body;
    }

    @Test
    void aV6AnswerThePeerRejectedForAPreambleIsReadTolerantly() {
        var request = GradingPromptFixtures.requestV6();
        String raw = "Here is my grading:\n```json\n" + GradingPromptFixtures.OUTPUT_V6 + "```\nHope it helps.";

        var failed = schemaInvalidReceipt(request, raw);
        var completed = read(request, 200, failed.toString());

        assertThat(completed).isInstanceOfSatisfying(GradingInferencePort.Completed.class, value -> {
            assertThat(value.scores()).hasSize(2);
            assertThat(value.credential()).isEqualTo(
                    new GradingInferencePort.Credential("ORGANIZATION", "NO_TEACHER_KEY", null));
        });
        // The same answer flagged as COMPLETED with schema_valid=false is read the same way.
        var flagged = receipt(request, "COMPLETED");
        flagged.putObject("output").put("schema_valid", false).put("raw_text", raw);
        assertThat(read(request, 200, flagged.toString())).isInstanceOf(GradingInferencePort.Completed.class);
    }

    @Test
    void aV6DecimalScoreThePeerRejectedIsCoerced() {
        var request = GradingPromptFixtures.requestV6();
        String raw = GradingPromptFixtures.OUTPUT_V6.replace("\"score\":90", "\"score\":\"85\"")
                .replace("\"score\":50", "\"score\":50.0");

        var outcome = read(request, 200, schemaInvalidReceipt(request, raw).toString());

        assertThat(outcome).isInstanceOfSatisfying(GradingInferencePort.Completed.class, value ->
                assertThat(value.scores()).extracting(score -> score.score().intValue()).containsExactly(50, 85));
    }

    @Test
    void aV6AnswerThatIsReallyBrokenStillAsksForARepair() {
        var request = GradingPromptFixtures.requestV6();

        var failed = read(request, 200, schemaInvalidReceipt(request, "not json at all").toString());

        assertThat(failed).isInstanceOfSatisfying(GradingInferencePort.Failed.class, value -> {
            assertThat(value.reason()).isEqualTo("SCHEMA_INVALID");
            assertThat(value.schemaErrors()).hasSize(1);
        });
        var flagged = receipt(request, "COMPLETED");
        flagged.putObject("output").put("schema_valid", false).put("raw_text", "not json at all");
        assertThat(read(request, 200, flagged.toString())).isEqualTo(new GradingInferencePort.Failed("INVALID_RESPONSE"));
    }

    @Test
    void aV5SchemaInvalidReceiptIsUnchanged() {
        var request = GradingPromptFixtures.requestV5("es");

        var failed = read(request, 200, schemaInvalidReceipt(request, GradingPromptFixtures.OUTPUT_V6).toString());

        assertThat(failed).isInstanceOfSatisfying(GradingInferencePort.Failed.class, value -> {
            assertThat(value.reason()).isEqualTo("SCHEMA_INVALID");
            assertThat(value.schemaErrors()).hasSize(1);
        });
        var flagged = receipt(request, "COMPLETED");
        flagged.putObject("output").put("schema_valid", false).put("raw_text", GradingPromptFixtures.OUTPUT_V6);
        assertThat(read(request, 200, flagged.toString())).isEqualTo(new GradingInferencePort.Failed("INVALID_RESPONSE"));
    }

    private GradingInferencePort.Outcome read(GradingInferenceRequest request, int status, String body) {
        return reader.read(request, HASH, new LlmInferenceTransport.Response(status, body, null));
    }

    private static tools.jackson.databind.node.ObjectNode receipt(GradingInferenceRequest request, String status) {
        var body = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
        body.put("contract_version", 1);
        body.put("inference_id", request.inferenceId().toString());
        body.put("request_sha256", HASH);
        body.put("status", status);
        return body;
    }

    private static GradingInferenceRequest request() {
        var selection = new RepositoryGradingSelection("attempt", "challenge", RepositoryGradingSelection.Mode.LLM,
                new GradingRubricVersion(UUID.randomUUID(), "challenge", 1, "practical-grading-v2", DefaultGradingRubric.create()));
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", "a".repeat(40),
                ProgrammingLanguage.JAVA, "Implement addition",
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()));
        return new GradingInferenceRequest(UUID.randomUUID(), selection, submission,
                new GradingInferenceRequest.ExecutionEvidence("sandbox-1", 2, 2, 1, 0));
    }
}
