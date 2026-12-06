package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CodeOriginBreakdown;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiTurnResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageResponse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Contract 09: the usage summary and the turn reconstruction are built from the AI events. */
class AiUsageServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant T0 = Instant.parse("2026-11-09T12:00:00Z");
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String FINGERPRINT = "sha256:" + "ab".repeat(32);

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final CodeProvenanceService provenance = mock(CodeProvenanceService.class);
    private final FinalCodeAiSimilarityService similarity = mock(FinalCodeAiSimilarityService.class);
    private final AiEvidenceProperties properties = new AiEvidenceProperties(
            new AiEvidenceProperties.AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5), Duration.ofSeconds(10)),
            null, new AiEvidenceProperties.Usage(Duration.ofMinutes(10), 0.7), null);
    private final AiUsageService service = new AiUsageService(events,
            new AgentEditCorrelationService(events, properties, MAPPER), provenance, similarity, properties, MAPPER);

    /** The AI events of the real attempt ee8b271b: 22 requests, 14 of them empty continuations of the agent. */
    private static List<JsonNode> fixture() {
        try (java.io.InputStream stream = AiUsageServiceTest.class
                .getResourceAsStream("/assessment/fixtures/attempt-ee8b271b-ai-events.json")) {
            return List.copyOf(MAPPER.readTree(stream).values().stream().toList());
        } catch (java.io.IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }

    private static List<AttemptEvent> fixtureEvents(String stream) {
        List<AttemptEvent> result = new java.util.ArrayList<>();
        long seq = 0;
        for (JsonNode node : fixture()) {
            if (stream.equals(node.path("stream").asString())) {
                result.add(new AttemptEvent(UUID.nameUUIDFromBytes(("e" + seq).getBytes()), SESSION, seq++,
                        node.path("type").asString(), Instant.parse(node.path("server_ts").asString()),
                        Instant.parse(node.path("client_ts").asString()), node.path("payload").toString()));
            }
        }
        return result;
    }

    private void givenTheRealAttempt() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.empty());
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(fixtureEvents("SERVER"));
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(fixtureEvents("CLIENT"));
    }

    @Test
    void legacyAttemptCountsOnlyStudentMessages() {
        givenTheRealAttempt();

        AiUsageResponse usage = service.usage(ATTEMPT);

        assertThat(usage.messagesByProfile().agent()).isEqualTo(8);
        assertThat(usage.messagesByProfile().ask()).isZero();
        assertThat(usage.messagesByProfile().tutor()).isZero();
        // Every request is still a step of the model: 8 questions and 14 continuations.
        assertThat(usage.steps()).isEqualTo(22);
        assertThat(usage.turns()).hasSize(6);
    }

    @Test
    void theUsageCarriesTheBudgetFiguresWhenTheReaderIsWiredAndNothingWhenItIsNot() {
        givenTheRealAttempt();
        assertThat(service.usage(ATTEMPT).aiBudget()).isNull();
        var reader = mock(ar.edu.utn.frc.tup.p4.assistant.application.AssistantBudgetReader.class);
        var figures = new ar.edu.utn.frc.tup.p4.assistant.application.AiBudget(8, 10, 22);
        when(reader.usage(ATTEMPT, 8)).thenReturn(Optional.of(figures));
        service.setBudgets(reader);

        AiUsageResponse usage = service.usage(ATTEMPT);

        // The evidence turns (the 8 student questions) are what an attempt without turn marks falls back to.
        assertThat(usage.aiBudget()).isEqualTo(figures);
        assertThat(usage.steps()).isEqualTo(22);
    }

    @Test
    void theUsageOmitsTheBudgetWhenTheAttemptHasNoBudgetAndNoSteps() {
        givenTheRealAttempt();
        var reader = mock(ar.edu.utn.frc.tup.p4.assistant.application.AssistantBudgetReader.class);
        when(reader.usage(ATTEMPT, 8)).thenReturn(Optional.empty());
        service.setBudgets(reader);

        assertThat(service.usage(ATTEMPT).aiBudget()).isNull();
    }

    @Test
    void newFormatResponseWithoutRequestStillCountsTokens() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.empty());
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"interactionKey\":\"k1\",\"aiPolicy\":\"AGENT\",\"initiator\":\"STUDENT\","
                        + "\"turnId\":\"t1\",\"message\":\"fix it\"}"),
                server("AI_RESPONSE", 1, "{\"interactionKey\":\"k1\",\"turnId\":\"t1\",\"promptTokens\":10,"
                        + "\"completionTokens\":5}"),
                server("AI_RESPONSE", 2, "{\"interactionKey\":\"k2\",\"turnId\":\"t1\",\"stepId\":\"s2\","
                        + "\"continuation\":true,\"message\":\"done\",\"promptTokens\":7,\"completionTokens\":3}")));

        AiUsageResponse usage = service.usage(ATTEMPT);

        assertThat(usage.promptTokens()).isEqualTo(17);
        assertThat(usage.completionTokens()).isEqualTo(8);
        assertThat(usage.steps()).isEqualTo(2);
        assertThat(usage.messagesByProfile().agent()).isEqualTo(1);
    }

    @Test
    void anAttemptWithoutAiActivityReadsAsZerosAndNulls() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.empty());

        AiUsageResponse usage = service.usage(ATTEMPT);

        assertThat(usage.steps()).isZero();
        assertThat(usage.aiPolicy()).isNull();
        assertThat(usage.asksSolutionRatio()).isNull();
        assertThat(usage.finalCodeAiSimilarity()).isNull();
        assertThat(usage.turns()).isEmpty();
        assertThat(usage.interleaving().requestsWithoutActivity()).isZero();
    }

    @Test
    void summarizesTheConversationTheCostAndTheFollowUp() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(new CodeOriginBreakdown(140, 8, 4, 12, 3));
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.of(0.18));
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"aiPolicy\":\"ASSISTED\",\"attemptMode\":\"PRACTICE\","
                        + "\"intentLabel\":\"asks_solution\",\"message\":\"give me the full solution please\"}"),
                server("AI_RESPONSE", 5, "{\"promptTokens\":800,\"completionTokens\":90,\"state\":\"ANSWERED\"}"),
                server("AI_REQUEST", 400, "{\"aiPolicy\":\"ASSISTED\",\"intentLabel\":\"asks_how_to\","
                        + "\"message\":\"give me the full solution please\"}"),
                server("AI_RESPONSE", 405, "{\"promptTokens\":12,\"completionTokens\":10}"),
                server("AI_REQUEST", 900, "{\"aiPolicy\":\"ASSISTED\",\"intentLabel\":\"asks_how_to\","
                        + "\"message\":\"how do loops work\"}"),
                server("AI_REQUEST", 950, "{\"aiPolicy\":\"ASSISTED\",\"initiator\":\"AGENT_STEP\","
                        + "\"message\":\"ignored\"}"),
                server("AI_POLICY_DENIED", 960, "{\"aiPolicy\":\"ASSISTED\",\"reason\":\"TOOL_NOT_ALLOWED\"}"),
                server("AI_TURN_FINISHED", 1000, "{\"turnId\":\"turn-1\",\"steps\":3,\"durationMs\":60000,"
                        + "\"reason\":\"end\"}")));
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                client("FILE_CHANGED", 60, "{\"path\":\"a\"}"), client("RUN_STARTED", 70, "{}")));

        AiUsageResponse usage = service.usage(ATTEMPT);

        assertThat(usage.aiPolicy()).isEqualTo("ASSISTED");
        assertThat(usage.attemptMode()).isEqualTo("PRACTICE");
        assertThat(usage.messagesByProfile().ask()).isEqualTo(3);
        assertThat(usage.messagesByProfile().tutor()).isZero();
        assertThat(usage.steps()).isEqualTo(4);
        assertThat(usage.promptTokens()).isEqualTo(812);
        assertThat(usage.completionTokens()).isEqualTo(100);
        assertThat(usage.asksSolutionRatio()).isEqualTo(0.33);
        assertThat(usage.interleaving().requestsFollowedByEdit()).isEqualTo(1);
        assertThat(usage.interleaving().requestsFollowedByRun()).isEqualTo(1);
        assertThat(usage.interleaving().requestsWithoutActivity()).isEqualTo(2);
        assertThat(usage.reAsks()).isEqualTo(1);
        assertThat(usage.policyDenials()).isEqualTo(1);
        assertThat(usage.codeOriginBreakdown().agentAppliedLines()).isEqualTo(8);
        assertThat(usage.codeOriginBreakdown().humanLines()).isEqualTo(140);
        assertThat(usage.finalCodeAiSimilarity()).isEqualTo(0.18);
        assertThat(usage.turns()).singleElement().satisfies(turn -> {
            assertThat(turn.turnId()).isEqualTo("turn-1");
            assertThat(turn.startedAt()).isEqualTo(T0.plusSeconds(940).toString());
            assertThat(turn.steps()).isEqualTo(3);
            assertThat(turn.reason()).isEqualTo("end");
        });
    }

    @Test
    void theIntentOfTheLlmResponseWinsOverTheKeywordOneOfTheRequest() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.empty());
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"interactionKey\":\"k1\",\"intentLabel\":\"other\",\"message\":\"a\"}"),
                server("AI_RESPONSE", 1, "{\"interactionKey\":\"k1\",\"intentLabel\":\"asks_solution\"}"),
                server("AI_REQUEST", 10, "{\"interactionKey\":\"k2\",\"intentLabel\":\"asks_solution\","
                        + "\"message\":\"b\"}"),
                server("AI_RESPONSE", 11, "{\"interactionKey\":\"k2\"}")));

        assertThat(service.usage(ATTEMPT).asksSolutionRatio()).isEqualTo(1.0);
    }

    @Test
    void withoutAResponseIntentTheRequestIntentCounts() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.empty());
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"interactionKey\":\"k1\",\"intentLabel\":\"asks_solution\","
                        + "\"message\":\"a\"}"),
                server("AI_RESPONSE", 1, "{\"interactionKey\":\"k1\"}"),
                server("AI_REQUEST", 10, "{\"interactionKey\":\"k2\",\"intentLabel\":\"other\",\"message\":\"b\"}"),
                server("AI_RESPONSE", 11, "{\"interactionKey\":\"k2\",\"intentLabel\":\"asks_how_to\"}")));

        assertThat(service.usage(ATTEMPT).asksSolutionRatio()).isEqualTo(0.5);
    }

    @Test
    void anExplicitProfileWinsAndTheAgentPolicyDefaultsToAgent() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.empty());
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"aiPolicy\":\"AGENT\",\"profile\":\"ask\",\"message\":\"a\"}"),
                server("AI_REQUEST", 1, "{\"aiPolicy\":\"AGENT\",\"message\":\"b\"}"),
                server("AI_REQUEST", 2, "{\"message\":\"c\"}")));

        AiUsageResponse.MessagesByProfile profiles = service.usage(ATTEMPT).messagesByProfile();

        assertThat(profiles.ask()).isEqualTo(1);
        assertThat(profiles.agent()).isEqualTo(1);
        assertThat(profiles.tutor()).isEqualTo(1);
    }

    @Test
    void rebuildsATurnWithItsStepsToolCallsAndClassification() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"intentLabel\":\"asks_how_to\",\"message\":\"fix it\"}"),
                server("AI_TOOL_CALL", 4, toolCall("step_1", "read_file", "src/Main.java", 0)),
                server("AI_TOOL_CALL", 5, toolCall("step_1", "apply_patch", "src/Main.java", 4)),
                server("AI_TOOL_CALL", 20, toolCall("step_2", "apply_patch", "src/Other.java", 2)),
                server("AI_TURN_FINISHED", 61, "{\"turnId\":\"turn-1\",\"steps\":2,\"promptTokens\":9000,"
                        + "\"completionTokens\":1200,\"durationMs\":61000,\"reason\":\"end\"}")));
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                new AttemptEvent(UUID.randomUUID(), SESSION, 1, "EDITOR_INSERTION", T0.plusSeconds(6),
                        T0.plusSeconds(6), "{\"path\":\"src/Main.java\",\"textHash\":\"" + FINGERPRINT + "\"}")));

        AiTurnResponse turn = service.turn(ATTEMPT, "turn-1").orElseThrow();

        assertThat(turn.reason()).isEqualTo("end");
        assertThat(turn.promptTokens()).isEqualTo(9000);
        assertThat(turn.startedAt()).isEqualTo(T0.toString());
        assertThat(turn.finishedAt()).isEqualTo(T0.plusSeconds(61).toString());
        assertThat(turn.steps()).hasSize(2);
        assertThat(turn.steps().getFirst().intentLabel()).isEqualTo("asks_how_to");
        List<AiTurnResponse.ToolCall> calls = turn.steps().getFirst().toolCalls();
        assertThat(calls).extracting(AiTurnResponse.ToolCall::classification).containsExactly(null,
                "AGENT_APPLIED");
        assertThat(calls.get(1).toolCallId()).isEqualTo("step_1#2");
        assertThat(turn.steps().get(1).toolCalls().getFirst().classification()).isEqualTo("UNKNOWN");
    }

    @Test
    void turnReadsAsAConversation() {
        givenTheRealAttempt();

        AiTurnResponse turn = service.turn(ATTEMPT, "71fd4b45-e1de-4db3-8fcb-824a7e6fa4ea").orElseThrow();

        assertThat(turn.question()).isEqualTo("hace una clase if else");
        assertThat(turn.initiator()).isEqualTo("STUDENT");
        assertThat(turn.intent()).isEqualTo("asks_solution");
        assertThat(turn.editorContext()).isNull();
        assertThat(turn.steps()).hasSize(6);
        assertThat(turn.steps().getFirst().text()).startsWith("Voy a revisar el proyecto");
        assertThat(turn.steps().get(1).text()).isNull();
        assertThat(turn.steps().get(1).toolCalls()).extracting(AiTurnResponse.ToolCall::kind)
                .containsExactly("LIST", "READ");
        AiTurnResponse.ToolCall patch = turn.steps().get(3).toolCalls().getFirst();
        assertThat(patch.toolName()).isEqualTo("apply_patch");
        assertThat(patch.kind()).isEqualTo("EDIT");
        assertThat(patch.resolution()).isEqualTo("ACCEPTED");
        assertThat(patch.linesAdded()).isEqualTo(12);
        assertThat(turn.answer()).startsWith("[Código oculto: intentá escribirlo vos]");
        assertThat(turn.guardAction()).isEqualTo("TRIMMED");
        assertThat(turn.model()).isEqualTo("deepseek-v4.1-flash");
        assertThat(turn.durationMs()).isEqualTo(68086L);
        assertThat(turn.steps().getLast().latencyMs()).isEqualTo(3775L);
    }

    @Test
    void theUsageListNamesTheQuestionAndWhoStartedEachTurn() {
        givenTheRealAttempt();

        AiUsageResponse.Turn turn = service.usage(ATTEMPT).turns().stream()
                .filter(candidate -> "71fd4b45-e1de-4db3-8fcb-824a7e6fa4ea".equals(candidate.turnId())).findFirst()
                .orElseThrow();

        assertThat(turn.questionPreview()).isEqualTo("hace una clase if else");
        assertThat(turn.initiator()).isEqualTo("STUDENT");
    }

    @Test
    void aTurnOfTheSlimFormatLinksItsEditAndItsCommand() {
        String turn = "t-new";
        UUID commandId = UUID.fromString("33333333-3333-3333-3333-333333333333");
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"interactionKey\":\"k1\",\"turnId\":\"" + turn + "\",\"initiator\":\"STUDENT\","
                        + "\"message\":\"" + "x".repeat(200) + "\",\"editorContext\":{\"activePath\":\"src/A.cs\","
                        + "\"line\":4,\"neighbourFiles\":2}}"),
                server("AI_TOOL_CALL", 1, "{\"stepId\":\"s1\",\"turnId\":\"" + turn + "\",\"toolCallId\":\"call_a\","
                        + "\"toolName\":\"apply_patch\",\"kind\":\"EDIT\",\"allowed\":true,\"path\":\"src/A.cs\","
                        + "\"patchSha256\":\"p\",\"linesAdded\":2,\"linesRemoved\":1}"),
                server("AI_RESPONSE", 2, "{\"interactionKey\":\"k1\",\"turnId\":\"" + turn + "\",\"stepId\":\"s1\","
                        + "\"message\":\"patching\",\"guardAction\":\"NONE\"}"),
                server("AI_TOOL_CALL", 3, "{\"stepId\":\"s2\",\"turnId\":\"" + turn + "\",\"toolCallId\":\"call_b\","
                        + "\"toolName\":\"run_in_terminal\",\"kind\":\"COMMAND\",\"allowed\":true,"
                        + "\"command\":\"tpi-run test\"}"),
                server("AI_RESPONSE", 4, "{\"interactionKey\":\"k2\",\"turnId\":\"" + turn + "\",\"stepId\":\"s2\","
                        + "\"continuation\":true}")));
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                client("AGENT_EDIT_PROPOSED", 1, "{\"turnId\":\"" + turn + "\",\"toolCallId\":\"call_a\","
                        + "\"patchSha256\":\"p\"}"),
                client("AGENT_EDIT_RESOLVED", 2, "{\"turnId\":\"" + turn + "\",\"toolCallId\":\"call_a\","
                        + "\"resolution\":\"MODIFIED\"}")));
        when(events.findTerminalCommands(ATTEMPT)).thenReturn(List.of(new AttemptEvent(commandId, SESSION, 9,
                "PTY_COMMAND", T0.plusSeconds(3), T0.plusSeconds(3), "{\"turnId\":\"" + turn
                        + "\",\"toolCallId\":\"call_b\",\"launchedBy\":\"AGENT\"}")));

        AiTurnResponse read = service.turn(ATTEMPT, turn).orElseThrow();

        assertThat(read.editorContext()).isEqualTo(new AiTurnResponse.EditorContext("src/A.cs", 4, 2));
        assertThat(read.steps()).extracting(AiTurnResponse.Step::stepId).containsExactly("s1", "s2");
        assertThat(read.steps().getFirst().toolCalls().getFirst().resolution()).isEqualTo("MODIFIED");
        AiTurnResponse.ToolCall command = read.steps().get(1).toolCalls().getFirst();
        assertThat(command.command()).isEqualTo("tpi-run test");
        assertThat(command.outputEventId()).isEqualTo(commandId.toString());
        assertThat(read.answer()).isEqualTo("patching");
        JsonNode wire = MAPPER.valueToTree(read);
        assertThat(wire.get("steps").get(1).has("text")).isFalse();
        assertThat(wire.has("finished_at")).isFalse();
    }

    @Test
    void theUsageListCutsALongQuestionPreview() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.empty());
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"interactionKey\":\"k\",\"turnId\":\"t\",\"message\":\""
                        + "y".repeat(300) + "\"}"),
                server("AI_TURN_FINISHED", 5, "{\"turnId\":\"t\",\"steps\":1,\"durationMs\":1000}")));

        assertThat(service.usage(ATTEMPT).turns().getFirst().questionPreview()).hasSize(120);
    }

    @Test
    void anUnknownTurnIsEmptyAndAnUnfinishedTurnStillReads() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_TOOL_CALL", 4, toolCall("step_1", "apply_patch", "a", 1))));

        assertThat(service.turn(ATTEMPT, "nope")).isEmpty();
        AiTurnResponse open = service.turn(ATTEMPT, "turn-1").orElseThrow();
        assertThat(open.finishedAt()).isNull();
        assertThat(open.reason()).isNull();
        assertThat(service.analysis(ATTEMPT).matches()).hasSize(1);
    }

    @Test
    void wordOverlapIgnoresCaseAndPunctuation() {
        assertThat(AiUsageService.overlap("Fix the Loop!", "fix the loop")).isEqualTo(1.0);
        assertThat(AiUsageService.overlap("", "x")).isZero();
        assertThat(Set.of(AiUsageService.overlap("a b", "c d"))).containsExactly(0.0);
    }

    @Test
    void theUsageWireHasExactlyTheContractKeys() {
        when(provenance.originBreakdown(ATTEMPT)).thenReturn(CodeOriginBreakdown.EMPTY);
        when(similarity.similarity(ATTEMPT)).thenReturn(Optional.of(0.5));
        JsonNode wire = MAPPER.valueToTree(service.usage(ATTEMPT));

        assertThat(keys(wire)).containsExactlyInAnyOrder("attempt_id", "ai_policy", "attempt_mode",
                "messages_by_profile", "steps", "prompt_tokens", "completion_tokens", "asks_solution_ratio",
                "interleaving", "re_asks", "policy_denials", "code_origin_breakdown", "final_code_ai_similarity",
                "turns");
        assertThat(keys(wire.get("messages_by_profile"))).containsExactlyInAnyOrder("tutor", "ask", "agent");
        assertThat(keys(wire.get("interleaving"))).containsExactlyInAnyOrder("requests_followed_by_edit",
                "requests_followed_by_run", "requests_without_activity");
        assertThat(keys(wire.get("code_origin_breakdown"))).containsExactlyInAnyOrder("human_lines",
                "agent_applied_lines", "agent_applied_then_edited_lines", "ai_pasted_lines", "unknown_lines");
    }

    @Test
    void theTurnWireHasExactlyTheContractKeys() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server("AI_REQUEST", 0, "{\"intentLabel\":\"asks_how_to\"}"),
                server("AI_TOOL_CALL", 4, toolCall("step_1", "apply_patch", "a", 1)),
                server("AI_TURN_FINISHED", 61, "{\"turnId\":\"turn-1\",\"reason\":\"end\",\"durationMs\":61000}")));
        JsonNode wire = MAPPER.valueToTree(service.turn(ATTEMPT, "turn-1").orElseThrow());

        assertThat(keys(wire)).containsExactlyInAnyOrder("turn_id", "started_at", "finished_at", "reason",
                "prompt_tokens", "completion_tokens", "steps", "duration_ms");
        assertThat(keys(wire.get("steps").get(0))).containsExactlyInAnyOrder("step_id", "at", "intent_label",
                "tool_calls");
        assertThat(keys(wire.get("steps").get(0).get("tool_calls").get(0))).containsExactlyInAnyOrder(
                "tool_call_id", "tool_name", "path", "allowed", "lines_added", "lines_removed", "classification",
                "kind");
    }

    private static Set<String> keys(JsonNode node) {
        java.util.TreeSet<String> names = new java.util.TreeSet<>();
        node.propertyNames().forEach(names::add);
        return names;
    }

    private static String toolCall(String step, String tool, String path, int added) {
        return "{\"stepId\":\"" + step + "\",\"turnId\":\"turn-1\",\"toolName\":\"" + tool + "\",\"path\":\"" + path
                + "\",\"patchSha256\":\"p\",\"linesAdded\":" + added + ",\"linesRemoved\":0,\"fingerprints\":[\""
                + FINGERPRINT + "\"],\"allowed\":true}";
    }

    private static AttemptEvent server(String type, int offset, String payload) {
        return new AttemptEvent(UUID.randomUUID(), SESSION, offset, type, T0.plusSeconds(offset),
                T0.plusSeconds(offset), payload);
    }

    private static AttemptEvent client(String type, int offset, String payload) {
        return new AttemptEvent(UUID.randomUUID(), SESSION, offset, type, T0.plusSeconds(offset),
                T0.plusSeconds(offset), payload);
    }
}
