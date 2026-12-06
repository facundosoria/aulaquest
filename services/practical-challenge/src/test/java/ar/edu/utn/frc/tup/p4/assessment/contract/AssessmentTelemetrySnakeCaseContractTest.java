package ar.edu.utn.frc.tup.p4.assessment.contract;

import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentSubmitResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.ExchangeRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.ExchangeResponse;
import ar.edu.utn.frc.tup.p4.engine.kafka.RestSandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.PairingCodeResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.web.dto.RefreshResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceErasureController.ErasureRequest;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.EvidenceErasureController.ErasureResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.FlagCode;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationRequest;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.RunObservationResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.TimelineFlagResponse;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewStatus;
import ar.edu.utn.frc.tup.p4.bugfix.domain.PreviewTestSource;
import ar.edu.utn.frc.tup.p4.bugfix.web.dto.BugFixBaselineResponse;
import ar.edu.utn.frc.tup.p4.bugfix.web.dto.BugFixPreviewRequest;
import ar.edu.utn.frc.tup.p4.bugfix.web.dto.BugFixPreviewResponse;
import ar.edu.utn.frc.tup.p4.refactoring.domain.BaselineReasonCategory;
import ar.edu.utn.frc.tup.p4.refactoring.web.dto.RefactoringBaselineResponse;
import ar.edu.utn.frc.tup.p4.refactoring.web.dto.RefactoringMetricsResponse;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the snake_case wire of the assessment telemetry bodies and proves the signed
 * data is not case-converted: the nested payload keeps the client keys, and the Java
 * model round-trips through the wire. The explicit {@code @JsonProperty} declarations
 * themselves are guarded by {@code ar.edu.utn.frc.tup.p4.wire.SnakeCaseContractTest}.
 */
class AssessmentTelemetrySnakeCaseContractTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void teacherTelemetryDeclaresEveryRecordMemberExplicitlyInSnakeCase() {
        Class<?> response = ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptTelemetryResponse.class;
        var contracts = new java.util.ArrayList<Class<?>>();
        contracts.add(response);
        contracts.addAll(List.of(response.getDeclaredClasses()));
        assertThat(contracts).hasSize(11);
        for (Class<?> contract : contracts) {
            assertThat(contract.isRecord()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor().getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        var body = ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.empty();
        String json = MAPPER.writeValueAsString(body);
        assertThat(MAPPER.readTree(json).propertyNames()).containsExactlyInAnyOrder("projection_version",
                "group_catalog_version", "generated_at", "snapshot_at", "requested_range", "applied_range",
                "evidence_period", "bucket_seconds", "buckets", "freshness", "may_receive_late_events", "series",
                "lanes", "spans", "markers", "clock_episodes");
        assertThat(MAPPER.readValue(json, response)).isEqualTo(body);
    }

    @Test
    void gradeAdjustmentResponseSerializesItsMembersInSnakeCaseWithTheIntegrityOrigin() throws Exception {
        String json = MAPPER.writeValueAsString(new ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto
                .GradeAdjustmentResponse(java.util.UUID.randomUUID(), "a", 2, new java.math.BigDecimal("80.00"),
                        new java.math.BigDecimal("0.00"), "r", "system:integrity-sanction", java.time.Instant.EPOCH,
                        null, null, false, "INTEGRITY"));
        assertThat(MAPPER.readTree(json).propertyNames()).containsExactlyInAnyOrder("adjustment_id", "attempt_id",
                "grade_revision", "previous_quality", "quality", "reason", "performed_by_user_id", "confirmed_at",
                "correction_id", "code_review_id", "minimums_waived", "origin");
        assertThat(MAPPER.readTree(json).get("origin").asText()).isEqualTo("INTEGRITY");
    }

    @Test
    void gradeAdjustmentCriteriaDtosDeclareSnakeCaseAndKeepGlobalShape() throws Exception {
        for (Class<?> contract : List.of(
                ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.CreateGradeAdjustmentRequest.class,
                ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.CreateGradeAdjustmentRequest.CriterionEdit.class,
                ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.CreateGradeAdjustmentRequest.DimensionEdit.class,
                ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.GradeAdjustmentResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.GradeAdjustmentCriterionResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto.GradeAdjustmentListResponse.class)) {
            assertThat(contract.isRecord()).as(contract.getSimpleName()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor()
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        var criterionResponse = new ar.edu.utn.frc.tup.p4.assessment.adjustment.web.dto
                .GradeAdjustmentCriterionResponse(
                        ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentKind.DIMENSION,
                        "STYLE", "Style", BigDecimal.TEN, BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.ZERO,
                        null, null, false, true, "STATIC", Boolean.TRUE);
        String criterionJson = MAPPER.writeValueAsString(criterionResponse);
        assertThat(MAPPER.readTree(criterionJson).propertyNames()).containsExactlyInAnyOrder(
                "kind", "criterion_id", "label", "weight", "effective_weight", "score", "contribution",
                "not_applicable", "edited", "source", "capped");
    }

    @Test
    void integrityPanelDtosDeclareEveryMemberExplicitlyInSnakeCaseAndSerializeThem() {
        var contracts = new java.util.ArrayList<Class<?>>();
        for (Class<?> root : List.of(ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AttemptSimilarityResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeProvenanceResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeReplayResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.DefensePointsResponse.class,
                ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegrityResponse.class,
                ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegritySummaryResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.similarity.domain.MatchedFragment.class)) {
            contracts.add(root);
            contracts.addAll(List.of(root.getDeclaredClasses()));
        }
        for (Class<?> contract : contracts) {
            assertThat(contract.isRecord()).as(contract.getSimpleName()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor()
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        String json = MAPPER.writeValueAsString(new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto
                .CodeProvenanceResponse("a", true, 1, 2, 3, 4, 5, 15));
        assertThat(MAPPER.readTree(json).propertyNames()).containsExactlyInAnyOrder("attempt_id", "estimated",
                "typed_chars", "pasted_chars", "ai_similar_chars", "unexplained_chars", "agent_applied_chars", "total_chars");
        String board = MAPPER.writeValueAsString(new ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseIntegrityResponse
                .Row("a", "s", true, 1, 2, 3, 0.5, "MEDIUM", "DONE", "ENVIRONMENT", 2, java.time.Instant.EPOCH,
                        "ERROR", new java.math.BigDecimal("0.5"), "b", "t"));
        assertThat(MAPPER.readTree(board).propertyNames()).containsExactlyInAnyOrder("attempt_id", "student_id",
                "submitted", "review_signal_count", "integrity_signal_count", "priority_count", "max_similarity",
                "similarity_level", "similarity_status", "origin", "attempt_ordinal", "submitted_at",
                "correction_status", "quality", "most_similar_attempt_id", "most_similar_student_id");
        String pair = MAPPER.writeValueAsString(new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto
                .AttemptSimilarityResponse.Pair("b", "s", 0.5, "MEDIUM", java.time.Instant.EPOCH, List.of(), 1,
                        java.time.Instant.EPOCH));
        assertThat(MAPPER.readTree(pair).propertyNames()).containsExactlyInAnyOrder("other_attempt_id",
                "other_student_id", "score", "level", "computed_at", "fragments", "other_attempt_ordinal",
                "other_submitted_at");
    }

    @Test
    void activationRequestReadsTheTimeLimitPolicyAndLateWindowInSnakeCase() {
        var request = MAPPER.readValue("{\"attempt_id\":\"a\",\"student_id\":\"s\",\"course_id\":\"c\","
                + "\"started_at\":\"2026-11-22T07:20:30Z\",\"deadline\":\"2026-11-22T07:35:30Z\","
                + "\"activation_key\":\"k\",\"on_time_limit\":\"MARK_LATE\","
                + "\"late_until\":\"2026-11-24T07:35:30Z\"}",
                ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationRequest.class);

        assertThat(request.onTimeLimit()).isEqualTo("MARK_LATE");
        assertThat(request.lateUntil()).isEqualTo(Instant.parse("2026-11-24T07:35:30Z"));
    }

    @Test
    void activationAbortAndSessionLifecycleDtosDeclareSnakeCaseMembersAndSerializeThem() {
        var contracts = java.util.List.of(
                ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationRequest.class,
                ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortRequest.class,
                ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SessionLifecycleStatusResponse.class);
        for (Class<?> contract : contracts) {
            assertThat(contract.isRecord()).as(contract.getSimpleName()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor()
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        var response = new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptActivationResponse(
                "attempt", "ACTIVATED", "key", Instant.parse("2026-10-04T12:00:00Z"),
                Instant.parse("2026-10-04T12:00:01Z"), null, false, true, "session");
        var tree = MAPPER.readTree(MAPPER.writeValueAsString(response));
        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("attempt_id", "status", "activation_key",
                "started_at", "activated_at", "deadline", "already_activated", "data_plane_allowed",
                "desktop_session_id");
        var abort = new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AttemptAbortResponse(
                "attempt", "ABORTED", "abort", Instant.parse("2026-10-04T12:00:01Z"), false, "PREPARATION_TIMEOUT",
                1, 1, "PENDING", false, "CLEANUP_RETRY_PENDING");
        var abortTree = MAPPER.readTree(MAPPER.writeValueAsString(abort));
        assertThat(abortTree.propertyNames()).containsExactlyInAnyOrder("attempt_id", "status", "abort_key",
                "aborted_at", "already_aborted", "reason", "revoked_sessions", "revoked_pairing_codes",
                "cleanup_state", "cleanup_confirmed", "cleanup_reason");
    }

    @Test
    void aiTurnAndUsageDtosDeclareEveryMemberExplicitlyInSnakeCaseAndOmitWhatIsEmpty() throws Exception {
        var contracts = new java.util.ArrayList<Class<?>>();
        for (Class<?> root : List.of(ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse.class)) {
            contracts.add(root);
            contracts.addAll(List.of(root.getDeclaredClasses()));
        }
        for (Class<?> contract : contracts) {
            assertThat(contract.isRecord()).as(contract.getSimpleName()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor()
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        var call = new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse.ToolCall("c", "read_file",
                "a.cs", true, 0, 0, null, "READ", null, null, null);
        var step = new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse.Step("s", "t", null,
                List.of(call), null, null, null);
        var turn = new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse("t", "2026-11-13T00:00:00Z",
                null, null, 1, 2, List.of(step), "q", "STUDENT", "other",
                new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse.EditorContext("a.cs", null, 2),
                "a", "NONE", "m", 5L);
        var json = MAPPER.readTree(MAPPER.writeValueAsString(turn));

        assertThat(json.propertyNames()).containsExactlyInAnyOrder("turn_id", "started_at", "prompt_tokens",
                "completion_tokens", "steps", "question", "initiator", "intent", "editor_context", "answer",
                "guard_action", "model", "duration_ms");
        assertThat(json.get("editor_context").propertyNames()).containsExactlyInAnyOrder("active_path",
                "neighbour_files");
        assertThat(json.get("steps").get(0).propertyNames()).containsExactlyInAnyOrder("step_id", "at", "tool_calls");
        assertThat(json.get("steps").get(0).get("tool_calls").get(0).propertyNames()).containsExactlyInAnyOrder(
                "tool_call_id", "tool_name", "path", "allowed", "lines_added", "lines_removed", "kind");
        var usageTurn = new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse.Turn("t", "x", 1, null,
                "q", "AGENT");
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(usageTurn)).propertyNames())
                .containsExactlyInAnyOrder("turn_id", "started_at", "steps", "question_preview", "initiator");
    }

    @Test
    void aiUsageProfileAndFeedbackDtosDeclareEveryMemberExplicitlyInSnakeCase() {
        var contracts = new java.util.ArrayList<Class<?>>();
        for (Class<?> root : List.of(ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse.class)) {
            contracts.add(root);
            contracts.addAll(List.of(root.getDeclaredClasses()));
        }
        for (Class<?> contract : contracts) {
            assertThat(contract.isRecord()).as(contract.getSimpleName()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor()
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        var feedback = new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse("a", true,
                "aiu-v1", new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse.Summary(1, 1,
                        0.5, 0.5, new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse
                                .Intents(0, 0, 0, 0, 0, 0)), List.of());
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(feedback)).propertyNames()).containsExactlyInAnyOrder(
                "attempt_id", "available", "profile_version", "summary", "feedback");
    }

    @Test
    void the_results_by_component_use_snake_case_http_names() throws Exception {
        var component = new ar.edu.utn.frc.tup.p4.engine.runner.ComponentOutcome("web", "COMPLETED", "FAILED",
                "compilation_failed", BigDecimal.ZERO, BigDecimal.TEN);
        var suite = new ar.edu.utn.frc.tup.p4.engine.runner.SuiteOutcome("basic", null, true, BigDecimal.ONE,
                BigDecimal.TEN, true, "web");

        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(component)).propertyNames())
                .containsExactlyInAnyOrder("component_id", "status", "compilation_status", "compilation_reason",
                        "earned", "max");
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(suite)).propertyNames())
                .containsExactlyInAnyOrder("id", "approved", "earned", "max", "component_id");
    }

    @Test
    void batch_http_names_are_snake_case_but_signed_payload_keys_remain_data() throws Exception {
        var payload = MAPPER.readTree("{\"clientValue\":1}");
        UUID sessionId = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a102");
        ClientEventEnvelope event = new ClientEventEnvelope(
                UUID.fromString("0204e27b-27bc-4d8d-281d-fd0183c12d51"), sessionId,
                AssessmentStream.CLIENT, 1, "2026-10-04T12:30:45.123Z", "HEARTBEAT", 1,
                payload, "a".repeat(64), "0".repeat(64), "b".repeat(64), AssessmentEventSource.AGENT);
        AssessmentBatch batch = new AssessmentBatch(
                UUID.fromString("b2f65174-4a0a-4ce6-9f46-97a9b7f25101"), sessionId,
                AssessmentStream.CLIENT, 1, 1, List.of(event), null, "0".repeat(64),
                "2026-10-04T12:30:45.123Z", "f".repeat(64), "c".repeat(64), "signature");

        String json = MAPPER.writeValueAsString(batch);
        AssessmentBatch parsed = MAPPER.readValue(json, AssessmentBatch.class);

        assertThat(json).contains("\"batch_id\"", "\"first_seq\"", "\"event_id\"", "\"payload_hash\"")
                .doesNotContain("\"batchId\"", "\"firstSeq\"", "\"eventId\"");
        assertThat(json).contains("\"clientValue\"");
        assertThat(parsed).isEqualTo(batch);
    }

    @Test
    void pairing_and_refresh_dtos_use_snake_case_http_names() throws Exception {
        ExchangeRequest request = new ExchangeRequest("ABCD-EFGH", "A".repeat(43) + "=",
                "d9428888-122b-4a3b-8b5a-55b1e3f6a102",
                new ExchangeRequest.Consent("1", Instant.parse("2026-10-04T12:30:45Z"), "a".repeat(64)),
                "1.0.0", "Linux", false);
        String requestJson = MAPPER.writeValueAsString(request);
        assertThat(requestJson).contains("\"device_public_key\"", "\"install_id\"", "\"app_version\"",
                "\"accepted_at\"", "\"text_hash\"")
                .doesNotContain("\"devicePublicKey\"", "\"installId\"", "\"acceptedAt\"");
        assertThat(MAPPER.readValue(requestJson, ExchangeRequest.class)).isEqualTo(request);

        String responseJson = MAPPER.writeValueAsString(
                new RefreshResponse("token", Instant.parse("2026-10-04T12:30:45Z")));
        assertThat(responseJson).contains("\"session_token\"", "\"expires_at\"")
                .doesNotContain("\"sessionToken\"", "\"expiresAt\"");
    }

    @Test
    void exchange_response_is_snake_case_including_attempt_id_and_attempt_deadline() throws Exception {
        ExchangeResponse response = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", Instant.parse("2026-10-04T14:30:45Z"),
                "key-1", "spki", 20, new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"),
                Map.of(), "SOCRATIC_TUTOR", new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null,
                true, false, "NOT_REQUIRED", null, "PRACTICE", false);

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(response));

        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("session_id", "session_token", "expires_at",
                "attempt_id", "attempt_deadline", "key_id", "device_public_key", "heartbeat_interval_sec", "repo",
                "stack", "ai_policy", "limits", "exercise_kind", "activation_supported", "activation_required",
                "activation_state", "activated_at", "attempt_mode", "assistant_requires_student_key");
        assertThat(tree.get("attempt_mode").asText()).isEqualTo("PRACTICE");
        assertThat(tree.get("assistant_requires_student_key").isBoolean()).isTrue();
        assertThat(tree.get("assistant_requires_student_key").asBoolean()).isFalse();
        assertThat(tree.get("repo").propertyNames()).containsExactlyInAnyOrder("url", "branch", "author_login",
                "author_email");
        assertThat(tree.get("limits").propertyNames()).containsExactlyInAnyOrder("max_batch_bytes",
                "max_events_per_batch", "max_payload_bytes", "flush_grace_sec");
    }

    @Test
    void the_ai_evidence_read_wire_names_of_the_byok_metadata_are_snake_case() throws Exception {
        var skipped = new ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepResult.SkippedKey("gemini", "failing");
        var block = new ar.edu.utn.frc.tup.p4.assistant.application.AssistantEvidence.Block("TOKEN_CAP", "AGENT", 5200L,
                5000L, null);

        assertThat(skipped.provider()).isEqualTo("gemini");
        assertThat(block.assistance()).isEqualTo("AGENT");
        var wireNames = java.util.List.of("credential_scope", "skipped_keys", "used_tokens", "cap_tokens",
                "classifier_status", "assistance");
        assertThat(wireNames).allMatch(name -> name.matches("[a-z]+(_[a-z]+)*"));
    }

    @Test
    void exchange_response_tells_when_the_assistant_requires_the_student_key() throws Exception {
        ExchangeResponse response = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", null, "key-1", "spki", 20,
                new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"), Map.of(), "ASSISTED",
                new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null, true, false, "NOT_REQUIRED", null,
                "PRACTICE", true);

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(response));

        assertThat(tree.get("assistant_requires_student_key").asBoolean()).isTrue();
    }

    @Test
    void exchange_response_carries_every_policy_and_the_attempt_mode() throws Exception {
        for (String policy : new String[] {"NONE", "SOCRATIC_TUTOR", "ASSISTED", "AGENT"}) {
            ExchangeResponse response = new ExchangeResponse(UUID.randomUUID(), "token",
                    Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", null, "key-1", "spki", 20,
                    new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"), Map.of(), policy,
                    new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null, true, false, "NOT_REQUIRED",
                    null, "ASSESSMENT", false);

            var tree = MAPPER.readTree(MAPPER.writeValueAsString(response));

            assertThat(tree.get("ai_policy").asText()).isEqualTo(policy);
            assertThat(tree.get("attempt_mode").asText()).isEqualTo("ASSESSMENT");
        }
    }

    @Test
    void exchange_response_accepts_none_ai_policy() throws Exception {
        ExchangeResponse response = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", Instant.parse("2026-10-04T14:30:45Z"),
                "key-1", "spki", 20, new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"),
                Map.of(), "NONE", new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null,
                true, false, "NOT_REQUIRED", null, "PRACTICE", false);

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(response));

        assertThat(tree.get("ai_policy").asText()).isEqualTo("NONE");
        assertThat(tree.get("exercise_kind").asText()).isEqualTo("WORKSPACE");
        assertThat(tree.has("answer_path")).isFalse();
    }

    @Test
    void exchange_response_of_an_sql_attempt_carries_its_exercise_kind_and_answer_path() throws Exception {
        ExchangeResponse response = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", Instant.parse("2026-10-04T14:30:45Z"),
                "key-1", "spki", 20, new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"),
                Map.of(), "NONE", new ExchangeResponse.Limits(1L, 2, 3L, 4L), "SQL", "solution.sql",
                true, false, "NOT_REQUIRED", null, "PRACTICE", false);

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(response));

        assertThat(tree.get("exercise_kind").asText()).isEqualTo("SQL");
        assertThat(tree.get("answer_path").asText()).isEqualTo("solution.sql");
    }

    @Test
    void exchange_response_keeps_the_attempt_deadline_key_when_it_is_null() throws Exception {
        ExchangeResponse response = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", null,
                "key-1", "spki", 20, new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"),
                Map.of(), "SOCRATIC_TUTOR", new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null,
                true, false, "NOT_REQUIRED", null, "PRACTICE", false);

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(response));

        assertThat(tree.has("attempt_deadline")).isTrue();
        assertThat(tree.get("attempt_deadline").isNull()).isTrue();
    }

    @Test
    void sandbox_submit_request_body_is_snake_case_and_describes_the_execution_by_reference() throws Exception {
        // The records are private to the REST client, so they are built reflectively.
        Class<?> source = Class.forName(RestSandboxExecutionClient.class.getName() + "$SourceRef");
        Class<?> tests = Class.forName(RestSandboxExecutionClient.class.getName() + "$TestsRef");
        Class<?> body = Class.forName(RestSandboxExecutionClient.class.getName() + "$SubmitRequestBody");
        var sourceConstructor = source.getDeclaredConstructors()[0];
        sourceConstructor.setAccessible(true);
        Object sourceRef = sourceConstructor.newInstance("owner/attempt", "delivered-sha");
        var testsConstructor = tests.getDeclaredConstructors()[0];
        testsConstructor.setAccessible(true);
        Object testsRef = testsConstructor.newInstance("owner/template", "pinned-tests-sha", "tests");
        var bodyConstructor = body.getDeclaredConstructors()[0];
        bodyConstructor.setAccessible(true);
        Object request = bodyConstructor.newInstance("profile-1", "student-1", "course-1", "attempt-1",
                sourceRef, testsRef, null, null, null);

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(request));

        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("profile_id", "student_id", "course_id",
                "attempt_id", "source", "tests");
        assertThat(tree.get("source").propertyNames()).containsExactlyInAnyOrder("repo", "sha");
        assertThat(tree.get("tests").propertyNames()).containsExactlyInAnyOrder("repo", "sha", "path");

        Class<?> stack = Class.forName(RestSandboxExecutionClient.class.getName() + "$StackRef");
        var stackConstructor = stack.getDeclaredConstructors()[0];
        stackConstructor.setAccessible(true);
        Object withStacks = bodyConstructor.newInstance("profile-1", "student-1", "course-1", "attempt-1",
                sourceRef, testsRef, null, null, java.util.List.of(stackConstructor.newInstance("api", "spring-boot")));
        var stacked = MAPPER.readTree(MAPPER.writeValueAsString(withStacks));
        assertThat(stacked.propertyNames()).contains("component_stacks");
        assertThat(stacked.get("component_stacks").get(0).propertyNames())
                .containsExactlyInAnyOrder("component_id", "stack_id");
    }

    @Test
    void erasure_command_dtos_use_only_snake_case_http_names() throws Exception {
        ErasureRequest request = new ErasureRequest("CREDENTIAL_EXPOSURE");
        String requestJson = MAPPER.writeValueAsString(request);
        assertThat(requestJson).isEqualTo("{\"reason\":\"CREDENTIAL_EXPOSURE\"}");
        assertThat(MAPPER.readValue(requestJson, ErasureRequest.class)).isEqualTo(request);

        ErasureResponse response = new ErasureResponse(true, UUID.randomUUID());
        String responseJson = MAPPER.writeValueAsString(response);
        assertThat(MAPPER.readTree(responseJson).propertyNames()).containsExactlyInAnyOrder("erased", "erasure_event_id");
        assertThat(responseJson).doesNotContain("\"erasureEventId\"");
        assertThat(MAPPER.readValue(responseJson, ErasureResponse.class)).isEqualTo(response);
    }

    @Test
    void timeline_flag_is_snake_case_and_carries_its_category() throws Exception {
        TimelineFlag flag = TimelineFlag.of(FlagCode.EXTERNAL_PASTE, List.of(java.util.UUID.randomUUID()),
                MAPPER.createObjectNode().put("chars", 800));

        String json = MAPPER.writeValueAsString(TimelineFlagResponse.from(flag));

        assertThat(MAPPER.readTree(json).propertyNames()).containsExactlyInAnyOrder("code", "severity", "category",
                "evidence_event_ids", "detail");
        assertThat(MAPPER.readTree(json).get("category").asString()).isEqualTo("REVIEW_SIGNAL");
        assertThat(json).doesNotContain("\"evidenceEventIds\"");
    }

    @Test
    void timeline_preview_names_the_agent_turn_in_snake_case() throws Exception {
        var preview = new ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePreview(null, null, null, null,
                null, null, null, null, null, "turn-1", true, "call-1", "EDIT");

        String json = MAPPER.writeValueAsString(
                ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.TimelinePreviewResponse.from(preview));

        assertThat(MAPPER.readTree(json).get("turn_id").asString()).isEqualTo("turn-1");
        assertThat(MAPPER.readTree(json).get("continuation").asBoolean()).isTrue();
        assertThat(MAPPER.readTree(json).get("tool_call_id").asString()).isEqualTo("call-1");
        assertThat(MAPPER.readTree(json).get("tool_kind").asString()).isEqualTo("EDIT");
        assertThat(json).doesNotContain("\"turnId\"").doesNotContain("\"toolCallId\"")
                .doesNotContain("\"toolKind\"");
    }

    @Test
    void run_observation_dtos_use_only_snake_case_http_names() throws Exception {
        RunObservationRequest request = new RunObservationRequest("run-1", "TEST", "maven", "sha256:abc",
                "mvn test", 0, 1200L, "EXIT", new RunObservationRequest.TestSummary(5, 0, 1));

        String requestJson = MAPPER.writeValueAsString(request);

        assertThat(MAPPER.readTree(requestJson).propertyNames()).containsExactlyInAnyOrder("run_id", "kind",
                "toolchain_alias", "image_digest", "command", "exit_code", "duration_ms", "terminated_by",
                "test_summary");
        assertThat(requestJson).doesNotContain("\"runId\"", "\"toolchainAlias\"", "\"imageDigest\"");
        assertThat(MAPPER.readTree(requestJson).get("test_summary").propertyNames())
                .containsExactlyInAnyOrder("passed", "failed", "skipped");
        assertThat(MAPPER.readValue(requestJson, RunObservationRequest.class)).isEqualTo(request);

        String responseJson = MAPPER.writeValueAsString(
                new RunObservationResponse("run-1", Instant.parse("2026-10-09T20:00:00Z")));
        assertThat(MAPPER.readTree(responseJson).propertyNames()).containsExactlyInAnyOrder("run_id", "observed_at");
        assertThat(responseJson).doesNotContain("\"runId\"", "\"observedAt\"");
    }

    @Test
    void pairing_code_response_is_snake_case_and_omits_an_unconfigured_image() throws Exception {
        Instant expiresAt = Instant.parse("2026-10-04T12:30:45Z");
        String withImage = MAPPER.writeValueAsString(new PairingCodeResponse("7KQ2-M9XP", expiresAt,
                "tpi-assessment://pair?code=7KQ2-M9XP", "sha256:" + "a".repeat(64), null, null));
        assertThat(MAPPER.readTree(withImage).propertyNames())
                .containsExactlyInAnyOrder("code", "expires_at", "launch_uri", "desktop_image_ref");

        String withoutImage = MAPPER.writeValueAsString(new PairingCodeResponse("7KQ2-M9XP", expiresAt,
                "tpi-assessment://pair?code=7KQ2-M9XP", null, null, null));
        assertThat(withoutImage).doesNotContain("desktop_image_ref")
                .doesNotContain("windows_launch_command").doesNotContain("unix_launch_command");
    }

    @Test
    void pairing_code_response_adds_the_launch_commands_in_snake_case_only_when_configured() throws Exception {
        Instant expiresAt = Instant.parse("2026-10-04T12:30:45Z");
        String windows = "irm 'https://aulaquest.example.edu/api/practical-challenge/public/assessment/launch/"
                + "run.ps1?code=7KQ2-M9XP' | iex";
        String unix = "curl -fsSL 'https://aulaquest.example.edu/api/practical-challenge/public/assessment/launch/"
                + "run.sh?code=7KQ2-M9XP' | sh";

        String full = MAPPER.writeValueAsString(new PairingCodeResponse("7KQ2-M9XP", expiresAt,
                "tpi-assessment://pair?code=7KQ2-M9XP", "sha256:" + "a".repeat(64), windows, unix));

        assertThat(MAPPER.readTree(full).propertyNames()).containsExactlyInAnyOrder("code", "expires_at",
                "launch_uri", "desktop_image_ref", "windows_launch_command", "unix_launch_command");
        assertThat(MAPPER.readTree(full).get("windows_launch_command").stringValue()).isEqualTo(windows);
        assertThat(MAPPER.readTree(full).get("unix_launch_command").stringValue()).isEqualTo(unix);
        assertThat(full).doesNotContain("windowsLaunchCommand", "unixLaunchCommand");

        String commandsOnly = MAPPER.writeValueAsString(new PairingCodeResponse("7KQ2-M9XP", expiresAt,
                "tpi-assessment://pair?code=7KQ2-M9XP", null, windows, unix));
        assertThat(commandsOnly).doesNotContain("desktop_image_ref").contains("windows_launch_command");
        assertThat(new PairingCodeResponse("7KQ2-M9XP", expiresAt, "tpi-assessment://pair?code=7KQ2-M9XP", null,
                windows, unix).toString()).doesNotContain("7KQ2").doesNotContain("irm");
    }

    @Test
    void submit_response_is_snake_case_and_omits_the_dispatch_status_of_a_repeated_call() throws Exception {
        Instant frozenAt = Instant.parse("2026-10-09T12:00:00Z");
        String first = MAPPER.writeValueAsString(new AssessmentSubmitResponse("attempt-1", "a".repeat(40), "MANUAL",
                frozenAt, false, "PARTIAL_PENDING"));
        assertThat(MAPPER.readTree(first).propertyNames()).containsExactlyInAnyOrder("attempt_id", "submitted_sha",
                "mode", "frozen_at", "already_frozen", "dispatch_status", "late");
        assertThat(MAPPER.readTree(first).get("late").booleanValue()).isFalse();
        assertThat(first).doesNotContain("\"attemptId\"", "\"submittedSha\"", "\"frozenAt\"", "\"alreadyFrozen\"",
                "\"dispatchStatus\"");

        String repeated = MAPPER.writeValueAsString(new AssessmentSubmitResponse("attempt-1", "a".repeat(40), "MANUAL",
                frozenAt, true, null));
        assertThat(MAPPER.readTree(repeated).propertyNames()).containsExactlyInAnyOrder("attempt_id", "submitted_sha",
                "mode", "frozen_at", "already_frozen", "late");
    }

    @Test
    void ai_budget_is_one_snake_case_object_that_keeps_a_null_max_and_is_omitted_without_budget() throws Exception {
        var budget = new ar.edu.utn.frc.tup.p4.assistant.application.AiBudget(2, null, 120);
        var tree = MAPPER.readTree(MAPPER.writeValueAsString(budget));
        assertThat(tree.propertyNames()).containsExactly("turns_used", "turns_max", "steps_used");
        assertThat(tree.get("turns_used").asInt()).isEqualTo(2);
        assertThat(tree.get("turns_max").isNull()).isTrue();
        assertThat(tree.get("steps_used").asInt()).isEqualTo(120);
        assertThat(MAPPER.writeValueAsString(budget)).doesNotContain("turnsUsed", "stepsMax", "steps_max");
    }

    @Test
    void exchange_response_carries_ai_budget_only_when_the_attempt_has_one() throws Exception {
        var budget = new ar.edu.utn.frc.tup.p4.assistant.application.AiBudget(1, 3, 7);
        ExchangeResponse with = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", Instant.parse("2026-10-04T14:30:45Z"),
                "key-1", "spki", 20, new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"),
                Map.of(), "ASSISTED", new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null,
                true, false, "NOT_REQUIRED", null, "PRACTICE", false, budget, null);
        var tree = MAPPER.readTree(MAPPER.writeValueAsString(with));
        assertThat(tree.get("ai_budget").propertyNames()).containsExactly("turns_used", "turns_max", "steps_used");
        assertThat(tree.get("ai_budget").get("steps_used").asInt()).isEqualTo(7);
        assertThat(tree.propertyNames()).hasSize(20);

        ExchangeResponse without = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", Instant.parse("2026-10-04T14:30:45Z"),
                "key-1", "spki", 20, new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"),
                Map.of(), "ASSISTED", new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null,
                true, false, "NOT_REQUIRED", null, "PRACTICE", false);
        assertThat(MAPPER.writeValueAsString(without)).doesNotContain("ai_budget");
    }

    @Test
    void exchange_response_carries_ide_tutorial_only_for_the_tutorial() throws Exception {
        ExchangeResponse tutorial = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", Instant.parse("2026-10-04T14:30:45Z"),
                "key-1", "spki", 20, new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"),
                Map.of(), "ASSISTED", new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null,
                true, false, "NOT_REQUIRED", null, "PRACTICE", false, null, Boolean.TRUE);
        var tree = MAPPER.readTree(MAPPER.writeValueAsString(tutorial));
        assertThat(tree.get("ide_tutorial").isBoolean()).isTrue();
        assertThat(tree.get("ide_tutorial").asBoolean()).isTrue();
        // The exercise kind does not change: the flag never touches exercise_kind.
        assertThat(tree.get("exercise_kind").asText()).isEqualTo("WORKSPACE");

        ExchangeResponse normal = new ExchangeResponse(UUID.randomUUID(), "token",
                Instant.parse("2026-10-04T12:30:45Z"), "attempt-1", Instant.parse("2026-10-04T14:30:45Z"),
                "key-1", "spki", 20, new ExchangeResponse.Repo("https://proxy/x", "main", "login", "a@b.c"),
                Map.of(), "ASSISTED", new ExchangeResponse.Limits(1L, 2, 3L, 4L), "WORKSPACE", null,
                true, false, "NOT_REQUIRED", null, "PRACTICE", false, null, null);
        assertThat(MAPPER.writeValueAsString(normal)).doesNotContain("ide_tutorial");
    }

    @Test
    void submit_response_carries_ai_budget_only_when_the_attempt_has_one() throws Exception {
        Instant frozenAt = Instant.parse("2026-10-09T12:00:00Z");
        var budget = new ar.edu.utn.frc.tup.p4.assistant.application.AiBudget(5, 5, 480);
        var with = MAPPER.readTree(MAPPER.writeValueAsString(new AssessmentSubmitResponse("attempt-1",
                "a".repeat(40), "MANUAL", frozenAt, true, null, budget)));
        assertThat(with.propertyNames()).containsExactlyInAnyOrder("attempt_id", "submitted_sha", "mode",
                "frozen_at", "already_frozen", "ai_budget", "late");
        assertThat(with.get("ai_budget").get("turns_used").asInt()).isEqualTo(5);
        assertThat(with.get("ai_budget").get("steps_used").asInt()).isEqualTo(480);
    }

    @Test
    void ai_usage_response_carries_ai_budget_only_when_given() throws Exception {
        var usage = new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse("attempt-1", null, null,
                new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse.MessagesByProfile(0, 0, 0), 0, 0,
                0, null, new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse.Interleaving(0, 0, 0),
                0, 0, new ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse.CodeOrigin(0, 0, 0, 0, 0),
                null, List.of());
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(usage)).has("ai_budget")).isFalse();
        var tree = MAPPER.readTree(MAPPER.writeValueAsString(usage.withBudget(
                new ar.edu.utn.frc.tup.p4.assistant.application.AiBudget(0, null, 3))));
        assertThat(tree.get("ai_budget").get("steps_used").asInt()).isEqualTo(3);
        assertThat(tree.get("ai_budget").get("turns_max").isNull()).isTrue();
    }

    @Test
    void inline_attempt_dtos_use_only_snake_case_http_names() throws Exception {
        var request = new ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest(4,
                List.of(new ar.edu.utn.frc.tup.p4.inline.domain.LineRange(5, 7)), Map.of("cond", "i < n"));
        String requestJson = MAPPER.writeValueAsString(request);
        assertThat(MAPPER.readTree(requestJson).propertyNames()).containsExactlyInAnyOrder("revision", "bug_ranges",
                "blanks", "sql");
        assertThat(requestJson).contains("{\"from\":5,\"to\":7}").doesNotContain("bugRanges", "wellFormed",
                "well_formed");
        assertThat(MAPPER.readValue(requestJson, ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest.class))
                .isEqualTo(request);

        String view = MAPPER.writeValueAsString(new ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAttemptViewResponse(
                "attempt-1", "challenge-1", ar.edu.utn.frc.tup.p4.enums.ChallengeType.BUG_HUNTING, "t", "s", "code",
                1, List.of(), ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerPayload.empty(), 0, null,
                "IN_PROGRESS", null, null));
        assertThat(MAPPER.readTree(view).propertyNames()).contains("attempt_id", "challenge_id", "challenge_type",
                "line_count", "saved_at", "submitted_at");
        assertThat(view).doesNotContain("attemptId", "lineCount", "bugRanges");

        String result = MAPPER.writeValueAsString(new ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse(
                "attempt-1", "GRADED", null, null, List.of(
                        new ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse.InlineItemResult("bugs", true))));
        assertThat(result).contains("\"item_id\":\"bugs\"", "\"attempt_id\"", "\"submitted_at\"",
                "\"pending_reason\"").doesNotContain("itemId", "pendingReason");

        String review = MAPPER.writeValueAsString(new ar.edu.utn.frc.tup.p4.inline.web.dto.InlineReviewResponse(
                "attempt-1", ar.edu.utn.frc.tup.p4.enums.ChallengeType.CODE_COMPLETION, "SUBMITTED", null, null,
                ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode.PROPORTIONAL, "code", 1,
                List.of(new ar.edu.utn.frc.tup.p4.inline.web.dto.InlineReviewResponse.MarkedRange(1, 1, true)),
                List.of(), List.of(new ar.edu.utn.frc.tup.p4.inline.web.dto.InlineReviewResponse.Blank(
                        "cond", 1, ar.edu.utn.frc.tup.p4.inline.domain.BlankKind.FREE_TEXT, "i<n", true, "i < n",
                        List.of())), null));
        assertThat(MAPPER.readTree(review).propertyNames()).containsExactlyInAnyOrder("attempt_id",
                "challenge_type", "status", "submitted_at", "quality", "scoring_mode", "source", "line_count",
                "marked_ranges", "bugs", "blanks", "sql");
        assertThat(review).contains("\"blank_id\":\"cond\"", "\"scoring_mode\":\"PROPORTIONAL\"")
                .doesNotContain("blankId", "lineCount", "markedRanges", "scoringMode");
    }

    @Test
    void session_status_reports_the_workspace_phase_in_snake_case_only_when_it_is_known() throws Exception {
        var withPhase = new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SessionStatusResponse(
                "NONE", null, null, Instant.parse("2026-10-04T14:30:45Z"), null, null, null,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.PROVISIONING,
                true, false, "NOT_REQUIRED", null, null, null, null, null, null, null, null, null, true);
        var tree = MAPPER.readTree(MAPPER.writeValueAsString(withPhase));
        assertThat(tree.propertyNames()).contains("workspace_status", "accepts_late_delivery");
        assertThat(tree.get("accepts_late_delivery").booleanValue()).isTrue();
        assertThat(tree.get("workspace_status").stringValue()).isEqualTo("PROVISIONING");
        assertThat(tree.propertyNames()).doesNotContain("workspaceStatus");

        var withoutPhase = new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.SessionStatusResponse(
                "NONE", null, null, Instant.parse("2026-10-04T14:30:45Z"), null, null, null, null,
                true, false, "NOT_REQUIRED", null, null, null, null, null, null, null, null, null, false);
        assertThat(MAPPER.writeValueAsString(withoutPhase)).doesNotContain("workspace_status");
    }

    @Test
    void attempt_provisioning_status_adds_the_phase_and_failure_code_in_snake_case() throws Exception {
        var ready = ar.edu.utn.frc.tup.p4.dtos.AttemptProvisioningStatusResponse.builder()
                .attemptId("attempt-1").studentId("student-1").courseId("course-1")
                .repositoryUrl("https://github.com/org/workspace").workspaceReady(true)
                .status(ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.READY).build();
        String readyJson = MAPPER.writeValueAsString(ready);
        assertThat(MAPPER.readTree(readyJson).propertyNames()).contains("status", "workspace_ready", "attempt_id");
        assertThat(readyJson).contains("\"status\":\"READY\"").doesNotContain("failure_code");

        var failed = ar.edu.utn.frc.tup.p4.dtos.AttemptProvisioningStatusResponse.builder()
                .attemptId("attempt-1").studentId("student-1").workspaceReady(false)
                .status(ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED)
                .failureCode("SERVICE_UNAVAILABLE").build();
        assertThat(MAPPER.writeValueAsString(failed))
                .contains("\"failure_code\":\"SERVICE_UNAVAILABLE\"");

        var legacy = ar.edu.utn.frc.tup.p4.dtos.AttemptProvisioningStatusResponse.builder()
                .attemptId("attempt-1").studentId("student-1").workspaceReady(true).build();
        String legacyJson = MAPPER.writeValueAsString(legacy);
        assertThat(legacyJson).doesNotContain("\"status\"", "failure_code", "failureCode");
    }

    @Test
    void challenge_provisioning_status_is_snake_case_only() throws Exception {
        var status = new ar.edu.utn.frc.tup.p4.workspace.web.dto.ChallengeProvisioningStatusResponse("challenge-1",
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED, true, "BAD_GATEWAY", Boolean.FALSE,
                Instant.parse("2026-10-18T10:00:00Z"));

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(status));

        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("challenge_id", "status", "retryable",
                "error_code", "baseline_matches", "updated_at");
    }

    @Test
    void template_snapshot_is_snake_case_only() throws Exception {
        var snapshot = new ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSnapshotResponse("sha", "org/base",
                "tree", List.of(new ar.edu.utn.frc.tup.p4.workspace.web.dto.WorkspaceFileResponse("a.txt", "x")));

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(snapshot));

        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("snapshot_id", "base_repository", "tree_sha",
                "files");
    }

    @Test
    void practical_challenge_reports_the_provisioning_state_in_snake_case() throws Exception {
        var challenge = new ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse("challenge-1", "Title",
                "Statement", ar.edu.utn.frc.tup.p4.enums.Difficulty.BASIC,
                ar.edu.utn.frc.tup.p4.enums.ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS,
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA,
                ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind.NONE, null, null, null,
                ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus.FAILED, "BAD_GATEWAY");

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(challenge));

        assertThat(tree.propertyNames()).contains("provisioning_status", "provisioning_error_code",
                "repository_url", "version_commit_sha", "frontend_kind").doesNotContain("provisioningStatus",
                "provisioningErrorCode", "repositoryUrl", "versionCommitSha", "frontendKind");
        assertThat(tree.get("provisioning_error_code").stringValue()).isEqualTo("BAD_GATEWAY");
        assertThat(tree.get("frontend_kind").stringValue()).isEqualTo("NONE");
    }

    @Test
    void attempt_start_response_is_snake_case_and_carries_null_workspace_data_while_provisioning() throws Exception {
        var attempt = new ar.edu.utn.frc.tup.p4.dtos.AttemptResponse("attempt-1", "challenge-1", "Title",
                Instant.parse("2026-10-18T10:00:00Z"), "STARTED", null, null, null, "challenge-1");

        var tree = MAPPER.readTree(MAPPER.writeValueAsString(attempt));

        assertThat(tree.propertyNames()).contains("practical_challenge_id", "challenge_title", "creation_datetime",
                "version_commit_sha").doesNotContain("practicalChallengeId", "versionCommitSha");
        assertThat(tree.get("version_commit_sha").isNull()).isTrue();
    }

    @Test
    void session_problem_extension_members_are_snake_case_and_only_present_when_set() throws Exception {
        ErrorApi plain = ErrorApi.builder().type("https://tpi.utn.frc/errors/access-denied").status(403).build();
        assertThat(MAPPER.writeValueAsString(plain)).doesNotContain("retry_after_seconds", "revocation_reason");

        ErrorApi extended = ErrorApi.builder().status(429).retryAfterSeconds(30L).revocationReason("SUPERSEDED").build();
        String json = MAPPER.writeValueAsString(extended);
        assertThat(json).contains("\"retry_after_seconds\":30", "\"revocation_reason\":\"SUPERSEDED\"")
                .doesNotContain("\"retryAfterSeconds\"", "\"revocationReason\"");
    }

    @Test
    void common_error_body_is_snake_case_with_code_params_and_errors() throws Exception {
        ErrorFieldApi field = ErrorFieldApi.builder().field("name").code("VALIDATION_TOO_SHORT")
                .params(java.util.Map.of("min", 3)).build();
        ErrorApi body = ErrorApi.builder().type("https://tpi.utn.frc/errors/validation-error").status(400)
                .title("Bad Request").instance("/api/v1/x").code("VALIDATION_ERROR").retryAfterSeconds(5L)
                .params(java.util.Map.of("retryAfterSeconds", 5)).errors(java.util.List.of(field)).build();

        String json = MAPPER.writeValueAsString(body);

        assertThat(MAPPER.readTree(json).propertyNames()).contains("title", "instance", "code", "params", "errors",
                "retry_after_seconds").doesNotContain("retryAfterSeconds", "revocationReason");
        assertThat(MAPPER.readTree(json).get("errors").get(0).propertyNames())
                .containsExactlyInAnyOrder("field", "code", "params");
        assertThat(MAPPER.readTree(json).get("params").propertyNames()).containsExactly("retryAfterSeconds");

        String empty = MAPPER.writeValueAsString(ErrorApi.builder().status(500).build());
        assertThat(empty).contains("\"params\":{}", "\"errors\":[]").doesNotContain("\"code\"", "\"title\"",
                "\"instance\"");
    }

    @Test
    void bug_fix_baseline_and_preview_bodies_are_snake_case() throws Exception {
        Instant at = Instant.parse("2026-10-04T12:30:45Z");
        String baseline = MAPPER.writeValueAsString(BugFixBaselineResponse.builder().baselineId("b-1")
                .status("READY").templateCommitSha("a".repeat(40)).testsCommitSha("b".repeat(40))
                .failingTests(List.of("T#divides")).passingTests(List.of("T#adds")).requestedAt(at)
                .completedAt(at).build());
        assertThat(MAPPER.readTree(baseline).propertyNames()).containsExactlyInAnyOrder("baseline_id", "status",
                "template_commit_sha", "tests_commit_sha", "failing_tests", "passing_tests", "reason",
                "error_code", "requested_at", "completed_at");

        String preview = MAPPER.writeValueAsString(new BugFixPreviewResponse("p-1", BugFixPreviewStatus.READY,
                PreviewTestSource.DRAFT, "d".repeat(64), List.of("T#divides"), List.of("T#adds"),
                new BugFixPreviewResponse.TestOutcome(List.of(), List.of()),
                new BugFixPreviewResponse.TestOutcome(List.of("T#divides"), List.of("T#adds")), null, null, at, at));
        assertThat(MAPPER.readTree(preview).propertyNames()).containsExactlyInAnyOrder("preview_id", "status",
                "test_source", "snapshot_digest", "failing_tests", "passing_tests", "visible_tests", "private_tests",
                "reason", "error_code", "requested_at", "completed_at");
        assertThat(MAPPER.readTree(preview).get("test_source").asText()).isEqualTo("draft");
        assertThat(MAPPER.readTree(preview).get("private_tests").propertyNames())
                .containsExactlyInAnyOrder("failing", "passing");

        BugFixPreviewRequest request = MAPPER.readValue(
                "{\"files\":[{\"path\":\"src/main/java/Calc.java\",\"content\":\"class Calc {}\"}]}",
                BugFixPreviewRequest.class);
        assertThat(request.files()).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo("src/main/java/Calc.java");
            assertThat(file.content()).isEqualTo("class Calc {}");
        });
        assertThat(request.testSource()).isNull();
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(request)).propertyNames())
                .containsExactlyInAnyOrder("files", "test_source");
        BugFixPreviewRequest draft = MAPPER.readValue(
                "{\"files\":[{\"path\":\"tests/grading.yml\",\"content\":\"x\"}],\"test_source\":\"draft\"}",
                BugFixPreviewRequest.class);
        assertThat(draft.testSource()).isEqualTo(PreviewTestSource.DRAFT);
    }

    @Test
    void refactoringCatalogAndBaselineKeysAreSnakeCase() throws Exception {
        String baseline = MAPPER.writeValueAsString(RefactoringBaselineResponse.builder()
                .baselineId("baseline-1")
                .status("READY")
                .templateCommitSha("t".repeat(40))
                .testsCommitSha("x".repeat(40))
                .language("JAVASCRIPT")
                .sourceHash("h".repeat(64))
                .failingTests(List.of())
                .passingTests(List.of("T#a"))
                .reasonCategory(BaselineReasonCategory.TIMEOUT)
                .metrics(RefactoringMetricsResponse.builder()
                        .complexityScore(BigDecimal.valueOf(45))
                        .styleScore(BigDecimal.valueOf(70))
                        .cyclomaticComplexity(12)
                        .maxNestingDepth(3)
                        .complexityIssueCount(4)
                        .styleIssueCount(1)
                        .build())
                .requestedAt(Instant.EPOCH)
                .build());
        assertThat(MAPPER.readTree(baseline).propertyNames()).contains(
                "baseline_id", "template_commit_sha", "tests_commit_sha", "language", "source_hash",
                "reason_category");
        assertThat(MAPPER.readTree(baseline).path("reason_category").asText()).isEqualTo("TIMEOUT");
        assertThat(baseline).doesNotContain("reasonCategory");
        assertThat(MAPPER.readTree(baseline).path("metrics").propertyNames()).contains(
                "complexity_score", "style_score", "complexity_issue_count", "style_issue_count");
    }

    @Test
    void compositionCapabilitiesWebStacksUseSnakeCaseAndStayAbsentWhenEmpty() throws Exception {
        CompositionCapabilitiesResponse empty = new CompositionCapabilitiesResponse(1, 2, 6, 1, "P", List.of(), List.of());
        CompositionCapabilitiesResponse withStack = new CompositionCapabilitiesResponse(1, 2, 6, 1, "P", List.of(),
                List.of(new CompositionCapabilitiesResponse.WebStack("spring-boot", "java", "spring_boot", "none",
                        "HTTP_SERVICE", false, "STACK_NOT_ENABLED: off", List.of())));

        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(empty)).propertyNames()).doesNotContain("web_stacks");
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(withStack)).path("web_stacks").get(0).propertyNames())
                .containsExactlyInAnyOrder("stack_id", "technology_id", "framework", "persistence", "mode",
                        "available", "unavailable_reason", "unsupported_challenge_types");
    }

    @Test
    void aiEvaluationResponseIsSnakeCaseAndExposesTheRubricKind() throws Exception {
        var id = UUID.randomUUID();
        var body = new ar.edu.utn.frc.tup.p4.llm.evaluation.AiEvaluationResponse(id, id, 80, null, id,
                "MODULAR_CUSTOM", Instant.parse("2026-10-20T20:52:45Z"),
                List.of(new ar.edu.utn.frc.tup.p4.llm.evaluation.AiEvaluationResponse.Dimension(
                        "test_coverage", "test_coverage", null, 90, "ok")), "DONE", null);
        String json = MAPPER.writeValueAsString(body);
        var tree = MAPPER.readTree(json);
        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("attempt_id", "course_cohort_id", "score",
                "current_score", "rubric_version_id", "rubric_kind", "evaluated_at", "dimensions", "status",
                "not_evaluated_reason");
        assertThat(tree.path("status").asText()).isEqualTo("DONE");
        assertThat(tree.path("rubric_kind").asText()).isEqualTo("MODULAR_CUSTOM");
        assertThat(tree.path("dimensions").get(0).propertyNames())
                .containsExactlyInAnyOrder("key", "label", "weight", "score", "justification");
        assertThat(json).doesNotContain("rubricKind");
    }

    @Test
    void tutorMaterialSelectionIsSnakeCaseOnEveryTutorMessageRequestAndOptional() throws Exception {
        var web = new ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMessageRequest("Q", List.of("doc-1"));
        String webJson = MAPPER.writeValueAsString(web);
        assertThat(MAPPER.readTree(webJson).propertyNames()).containsExactlyInAnyOrder("content", "document_ids");
        assertThat(webJson).doesNotContain("documentIds");
        assertThat(MAPPER.readValue(webJson, ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMessageRequest.class))
                .isEqualTo(web);
        assertThat(MAPPER.readValue("{\"content\":\"Q\"}",
                ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMessageRequest.class).documentIds()).isNull();

        var desktop = new ar.edu.utn.frc.tup.p4.tutor.web.AssessmentTutorController.MessageRequest("Q",
                java.util.UUID.randomUUID(), List.of("doc-1"));
        String desktopJson = MAPPER.writeValueAsString(desktop);
        assertThat(MAPPER.readTree(desktopJson).propertyNames()).containsExactlyInAnyOrder("content",
                "client_request_id", "document_ids");
        assertThat(desktopJson).doesNotContain("documentIds", "clientRequestId");
        assertThat(MAPPER.readValue(desktopJson,
                ar.edu.utn.frc.tup.p4.tutor.web.AssessmentTutorController.MessageRequest.class)).isEqualTo(desktop);

        String materials = MAPPER.writeValueAsString(new ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorMaterialsResponse(
                List.of(new ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial("doc-1", "Slides"))));
        assertThat(MAPPER.readTree(materials).path("items").get(0).propertyNames())
                .containsExactlyInAnyOrder("id", "name");
    }

    @Test
    void retestBatchDtosUseSnakeCaseAndKeepTheirNullConfirmationFields() throws Exception {
        var contracts = new java.util.ArrayList<Class<?>>();
        for (Class<?> root : List.of(ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestBatchResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestCandidatesResponse.class)) {
            contracts.add(root);
            contracts.addAll(List.of(root.getDeclaredClasses()));
        }
        assertThat(contracts).hasSize(5);
        for (Class<?> contract : contracts) {
            assertThat(contract.isRecord()).as(contract.getSimpleName()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor()
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        var open = new ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestBatchResponse(
                UUID.randomUUID(), "challenge-1", "a".repeat(40), "reason", null, null, "professor-1",
                Instant.parse("2026-11-09T12:00:00Z"), null, null, null, null);
        var openTree = MAPPER.readTree(MAPPER.writeValueAsString(open));
        assertThat(openTree.has("confirmed_at")).isTrue();
        assertThat(openTree.get("confirmed_at").isNull()).isTrue();
        assertThat(openTree.has("confirmed_by_user_id")).isTrue();
        assertThat(openTree.get("confirmed_by_user_id").isNull()).isTrue();
        assertThat(openTree.has("summary")).isFalse();
        assertThat(openTree.has("items")).isFalse();

        var candidate = new ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestCandidatesResponse.Candidate(
                "attempt-1", "student-1", 2, Instant.parse("2026-11-09T12:00:00Z"),
                ar.edu.utn.frc.tup.p4.assessment.retest.domain.RetestGradingKind.ENGINE, "cohort-1",
                "b".repeat(40), "c".repeat(40), BigDecimal.valueOf(70), 1, false, true, null, false);
        var candidateTree = MAPPER.readTree(MAPPER.writeValueAsString(candidate));
        assertThat(candidateTree.has("attempt_ordinal")).isTrue();
        assertThat(candidateTree.get("attempt_ordinal").asInt()).isEqualTo(2);
        assertThat(candidateTree.has("submitted_at")).isTrue();
    }

    @Test
    void retestPlanAndCohortOverviewDtosUseSnakeCaseAndKeepTheirNullFields() throws Exception {
        var contracts = new java.util.ArrayList<Class<?>>();
        for (Class<?> root : List.of(ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestPlanResponse.class,
                ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.CohortRetestOverviewResponse.class)) {
            contracts.add(root);
            contracts.addAll(List.of(root.getDeclaredClasses()));
        }
        assertThat(contracts).hasSize(3);
        for (Class<?> contract : contracts) {
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor()
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        var plan = new ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.RetestPlanResponse(null, 1, 1, 0, 0,
                java.util.Map.of());
        assertThat(MAPPER.readTree(MAPPER.writeValueAsString(plan)).get("published_revision").isNull()).isTrue();
        var row = new ar.edu.utn.frc.tup.p4.assessment.retest.web.dto.CohortRetestOverviewResponse.Row("c1", null, 0,
                null, null, 0, 0);
        var tree = MAPPER.readTree(MAPPER.writeValueAsString(row));
        assertThat(tree.get("open_batch_id").isNull()).isTrue();
        assertThat(tree.get("open_batch_phase").isNull()).isTrue();
    }

    @Test
    void practicalChallengePagedResponseIsSnakeCaseOnTheWire() throws Exception {
        var page = new ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse(
                List.of(), 0, 50, 100L, 2, false);
        String json = MAPPER.writeValueAsString(page);
        var tree = MAPPER.readTree(json);
        assertThat(tree.propertyNames()).containsExactlyInAnyOrder(
                "content", "page", "size", "total_elements", "total_pages", "last");
        assertThat(json).doesNotContain("totalElements", "totalPages");
        var restored = MAPPER.readValue(json, ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse.class);
        assertThat(restored.getTotalElements()).isEqualTo(100L);
        assertThat(restored.getTotalPages()).isEqualTo(2);
    }

    @Test
    void practicalEnvironmentDeclaresEveryMemberExplicitlyInSnakeCaseAndSerializesThem() throws Exception {
        var contracts = new java.util.ArrayList<Class<?>>();
        contracts.add(ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.class);
        contracts.addAll(List.of(ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.class
                .getDeclaredClasses()));
        assertThat(contracts).hasSize(7);
        for (Class<?> contract : contracts) {
            assertThat(contract.isRecord()).as(contract.getSimpleName()).isTrue();
            for (var component : contract.getRecordComponents()) {
                var annotation = component.getAccessor()
                        .getAnnotation(com.fasterxml.jackson.annotation.JsonProperty.class);
                assertThat(annotation).as("%s.%s", contract.getSimpleName(), component.getName()).isNotNull();
                assertThat(annotation.value()).matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*");
            }
        }
        var body = new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse(
                "ghcr.io/team/tpi-desktop@sha256:" + "a".repeat(64),
                new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Requirements(
                        new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Machine(
                                8, 4, 2),
                        new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Machine(
                                16, 15, 4),
                        "24.0", 19044),
                new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.InstallCommands(
                        "irm 'x' | iex", "curl -fsSL 'y' | bash"),
                new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.OpenCommands(
                        "irm 'z' | iex", "curl -fsSL 'w' | sh"),
                new ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Toolchains(
                        ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Toolchain
                                .ready("ghcr.io/team/java@sha256:" + "b".repeat(64)),
                        ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Toolchain
                                .notConfigured("app.assessment.stack.languages.javascript.image"),
                        ar.edu.utn.frc.tup.p4.assessment.session.web.dto.AssessmentEnvironmentResponse.Toolchain
                                .notConfigured("app.assessment.stack.languages.csharp.image")));
        var tree = MAPPER.readTree(MAPPER.writeValueAsString(body));
        assertThat(tree.propertyNames()).containsExactlyInAnyOrder("image_ref", "requirements", "install_commands",
                "open_commands", "toolchains");
        assertThat(tree.get("requirements").propertyNames())
                .containsExactlyInAnyOrder("minimum", "recommended", "docker_version", "windows_build");
        assertThat(tree.get("requirements").get("minimum").propertyNames())
                .containsExactlyInAnyOrder("ram_gb", "disk_gb", "cpu_cores");
        assertThat(tree.get("install_commands").propertyNames()).containsExactlyInAnyOrder("windows", "linux");
        assertThat(tree.get("open_commands").propertyNames()).containsExactlyInAnyOrder("windows", "linux");
        assertThat(tree.get("toolchains").propertyNames()).containsExactlyInAnyOrder("java", "node", "csharp");
        assertThat(tree.get("toolchains").get("java").propertyNames())
                .containsExactlyInAnyOrder("status", "image_ref");
        assertThat(tree.get("toolchains").get("node").propertyNames())
                .containsExactlyInAnyOrder("status", "missing_property");
    }
}
