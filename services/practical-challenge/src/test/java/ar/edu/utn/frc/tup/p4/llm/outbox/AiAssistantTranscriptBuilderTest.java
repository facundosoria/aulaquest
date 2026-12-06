package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AgentEditCorrelationService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AgentEditEventWriter;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The closing transcript gains the profile, the returned blocks and the agent actions; applied edits are stored. */
class AiAssistantTranscriptBuilderTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant T0 = Instant.parse("2026-11-09T12:00:00Z");
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String HASH = "sha256:" + "ab".repeat(32);

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final AiEvidenceProperties properties = new AiEvidenceProperties(
            new AiEvidenceProperties.AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5), Duration.ofSeconds(10)),
            null, null, null);
    private final AgentEditCorrelationService correlation = new AgentEditCorrelationService(events, properties,
            MAPPER);

    private void givenAnAgentExchange() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                event("AI_REQUEST", 0, "{\"interactionKey\":\"8c3d6f0a-0000-4000-8000-000000000001\","
                        + "\"aiPolicy\":\"AGENT\",\"message\":\"fix the bug\"}"),
                event("AI_RESPONSE", 3, "{\"interactionKey\":\"8c3d6f0a-0000-4000-8000-000000000001\","
                        + "\"message\":\"done\",\"codeFragments\":[{\"fingerprint\":\"" + HASH
                        + "\",\"normalizedFingerprint\":\"sha256:n\",\"lines\":4}]}"),
                event("AI_TOOL_CALL", 2, "{\"stepId\":\"s1\",\"turnId\":\"t1\",\"toolName\":\"apply_patch\","
                        + "\"path\":\"a.java\",\"patchSha256\":\"p\",\"linesAdded\":4,\"fingerprints\":[\"" + HASH
                        + "\"],\"allowed\":true}"),
                event("AI_REQUEST", 100, "{\"interactionKey\":\"tutor-1\",\"aiPolicy\":\"SOCRATIC_TUTOR\","
                        + "\"message\":\"hint\"}"),
                event("AI_REQUEST", 9000, "{\"interactionKey\":\"late\",\"aiPolicy\":\"ASSISTED\",\"message\":\"x\"}")));
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                new AttemptEvent(UUID.randomUUID(), SESSION, 1, "EDITOR_INSERTION", T0.plusSeconds(4),
                        T0.plusSeconds(4), "{\"path\":\"a.java\",\"textHash\":\"" + HASH + "\"}")));
    }

    @Test
    void anAgentExchangeBecomesProfiledTurnsWithBlocksAndClassifiedActions() {
        givenAnAgentExchange();

        List<TutorEvaluationSnapshot.Turn> turns = new AiAssistantTranscriptBuilder(events, correlation, MAPPER)
                .turns(ATTEMPT, T0.plusSeconds(1000));

        assertThat(turns).hasSize(2);
        assertThat(turns.getFirst().role()).isEqualTo("student");
        assertThat(turns.getFirst().profile()).isEqualTo("agent");
        assertThat(turns.getFirst().content()).isEqualTo("fix the bug");
        TutorEvaluationSnapshot.Turn answer = turns.get(1);
        assertThat(answer.role()).isEqualTo("tutor");
        assertThat(answer.returnedBlocks()).singleElement().satisfies(block -> {
            assertThat(block.fingerprint()).isEqualTo(HASH);
            assertThat(block.lines()).isEqualTo(4);
        });
        assertThat(answer.actions()).singleElement().satisfies(action -> {
            assertThat(action.toolName()).isEqualTo("apply_patch");
            assertThat(action.classification()).isEqualTo("AGENT_APPLIED");
            assertThat(action.at()).isEqualTo(T0.plusSeconds(2));
        });
        assertThat(turns.getFirst().interactionId()).isEqualTo(UUID.fromString("8c3d6f0a-0000-4000-8000-000000000001"));
    }

    @Test
    void theNewFieldsAreSnakeCaseAndAbsentForTheTutor() throws Exception {
        givenAnAgentExchange();
        TutorEvaluationSnapshot.Turn answer = new AiAssistantTranscriptBuilder(events, correlation, MAPPER)
                .turns(ATTEMPT, T0.plusSeconds(1000)).get(1);
        ObjectMapper wire = new ObjectMapper().findAndRegisterModules();

        String withBlocks = wire.writeValueAsString(answer);
        String tutor = wire.writeValueAsString(new TutorEvaluationSnapshot.Turn(UUID.randomUUID(), 0, "student", "q",
                T0, "completed", null, null, null));

        assertThat(withBlocks).contains("\"profile\":\"agent\"", "\"returned_blocks\"", "\"normalized_fingerprint\"",
                "\"tool_name\"", "\"classification\":\"AGENT_APPLIED\"");
        assertThat(tutor).doesNotContain("profile", "returned_blocks", "actions");
    }

    @Test
    void anAttemptWithOnlyTutorRequestsHasNoAssistantTurns() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                event("AI_REQUEST", 0, "{\"interactionKey\":\"k\",\"message\":\"hint\"}")));

        assertThat(new AiAssistantTranscriptBuilder(events, correlation, MAPPER).turns(ATTEMPT, T0.plusSeconds(10)))
                .isEmpty();
    }

    @Test
    void appliedAgentEditsAreStoredOnceInTheChainOfTheirSession() {
        givenAnAgentExchange();
        JdbcServerEventAppender appender = mock(JdbcServerEventAppender.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(appender.lockSession(SESSION)).thenReturn(true);
        when(jdbc.queryForObject(any(String.class), eq(Long.class), any(), any(), any())).thenReturn(0L);
        AgentEditEventWriter writer = new AgentEditEventWriter(correlation, appender, jdbc,
                Clock.fixed(T0, ZoneOffset.UTC));

        assertThat(writer.materialize(ATTEMPT)).isEqualTo(1);

        verify(appender).append(eq(SESSION), eq("AGENT_EDIT_APPLIED"), eq("EVIDENCE_STORE"),
                org.mockito.ArgumentMatchers.argThat((ObjectNode node) -> true
                        && "t1".equals(node.path("turnId").asString("")) && node.path("matchedInsertionSeq")
                        .asLong() == 1L && "s1#1".equals(node.path("toolCallId").asString(""))), eq(T0));
    }

    @Test
    void anEditAlreadyStoredOrNotApplied() {
        givenAnAgentExchange();
        JdbcServerEventAppender appender = mock(JdbcServerEventAppender.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        when(appender.lockSession(SESSION)).thenReturn(true);
        when(jdbc.queryForObject(any(String.class), eq(Long.class), any(), any(), any())).thenReturn(1L);

        assertThat(new AgentEditEventWriter(correlation, appender, jdbc, Clock.fixed(T0, ZoneOffset.UTC))
                .materialize(ATTEMPT)).isZero();
        verify(appender, never()).append(any(), any(), any(), any(), any());
    }

    @Test
    void anUnavailableEvidenceReaderDegradesToNoAssistantTurns() {
        when(events.findAiServerEvents(ATTEMPT)).thenThrow(
                new org.springframework.jdbc.BadSqlGrammarException("task", "SELECT", new java.sql.SQLException("x")));

        assertThat(new AiAssistantTranscriptBuilder(events, correlation, MAPPER).turns(ATTEMPT, T0)).isEmpty();
    }

    @Test
    void aReaderThatFindsNothingAlsoGivesNoTurns() {
        when(events.findAiServerEvents(ATTEMPT)).thenThrow(new java.util.NoSuchElementException());

        assertThat(new AiAssistantTranscriptBuilder(events, correlation, MAPPER).turns(ATTEMPT, T0)).isEmpty();
    }

    private static AttemptEvent event(String type, int offset, String payload) {
        return new AttemptEvent(UUID.randomUUID(), SESSION, offset, type, T0.plusSeconds(offset),
                T0.plusSeconds(offset), payload);
    }

    @Test
    void transcriptUsesTheCleanQuestion() {
        String message = "[Active file in the editor: src/Main.java, line 3]\\n[Content of src/Main.java, lines 1-1;"
                + " use it:]\\n```\\nclass Main {}\\n```\\nlevanta el backend";
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                event("AI_REQUEST", 0, "{\"interactionKey\":\"k1\",\"aiPolicy\":\"AGENT\",\"turnId\":\"t1\","
                        + "\"message\":\"" + message + "\"}"),
                event("AI_RESPONSE", 1, "{\"interactionKey\":\"k1\",\"turnId\":\"t1\",\"message\":\"reading\"}"),
                event("AI_RESPONSE", 3, "{\"interactionKey\":\"k2\",\"turnId\":\"t1\",\"stepId\":\"s2\","
                        + "\"continuation\":true,\"message\":\"done\"}"),
                event("AI_RESPONSE", 5, "{\"interactionKey\":\"k3\",\"turnId\":\"t1\",\"stepId\":\"s3\","
                        + "\"continuation\":true}")));

        List<TutorEvaluationSnapshot.Turn> turns = new AiAssistantTranscriptBuilder(events, correlation, MAPPER)
                .turns(ATTEMPT, T0.plusSeconds(10));

        assertThat(turns).extracting(TutorEvaluationSnapshot.Turn::role).containsExactly("student", "tutor", "tutor");
        assertThat(turns).extracting(TutorEvaluationSnapshot.Turn::content)
                .containsExactly("levanta el backend", "reading", "done");
    }

    @Test
    void aContinuationStepHasNoStudentTurnOfItsOwn() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                event("AI_REQUEST", 0, "{\"interactionKey\":\"k1\",\"aiPolicy\":\"AGENT\",\"message\":\"fix\","
                        + "\"continuation\":false}"),
                event("AI_RESPONSE", 1, "{\"interactionKey\":\"k1\",\"message\":\"reading\"}"),
                event("AI_REQUEST", 2, "{\"interactionKey\":\"k2\",\"aiPolicy\":\"AGENT\",\"message\":\"\","
                        + "\"continuation\":true}"),
                event("AI_RESPONSE", 3, "{\"interactionKey\":\"k2\",\"message\":\"done\"}")));

        List<TutorEvaluationSnapshot.Turn> turns = new AiAssistantTranscriptBuilder(events, correlation, MAPPER)
                .turns(ATTEMPT, T0.plusSeconds(10));

        assertThat(turns).extracting(TutorEvaluationSnapshot.Turn::role).containsExactly("student", "tutor", "tutor");
        assertThat(turns).extracting(TutorEvaluationSnapshot.Turn::content).containsExactly("fix", "reading", "done");
    }
}
