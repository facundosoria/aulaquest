package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties.AgentEdit;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.SessionClientStart;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.CrossStudentReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EditPaceProperties;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The AI signals are off by default and each one fires only on its own evidence. */
class AiSignalServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant T0 = Instant.parse("2026-11-09T12:00:00Z");
    private static final AgentEdit AGENT_EDIT = new AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5),
            Duration.ofSeconds(10));

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final CrossStudentReadRepository crossStudent = mock(CrossStudentReadRepository.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final EditPaceProperties editPace = new EditPaceProperties(500, Duration.ofSeconds(5),
            Duration.ofSeconds(30), 400, Duration.ofSeconds(60), 3);

    private AiSignalService service(boolean on) {
        AiEvidenceProperties.Signals signals = new AiEvidenceProperties.Signals(
                new AiEvidenceProperties.DelegatedStatement(on, 50),
                new AiEvidenceProperties.UnrecognizedClient(on, List.of("tpi-assistant")),
                new AiEvidenceProperties.CopilotCustomization(on, List.of(".github/copilot-instructions.md",
                        ".github/prompts/")),
                new AiEvidenceProperties.RevertThenPaste(on),
                new AiEvidenceProperties.LateAgentCompletion(on, Duration.ofMinutes(2)),
                new AiEvidenceProperties.AgentTestLoop(on, 2),
                new AiEvidenceProperties.SharedPrompt(on, 10));
        AiEvidenceProperties properties = new AiEvidenceProperties(AGENT_EDIT, null, null, signals);
        return new AiSignalService(events, new AgentEditCorrelationService(events, properties, json), crossStudent,
                properties, editPace, json);
    }

    @Test
    void everySignalIsOffByDefaultAndReadsNothing() {
        AiEvidenceProperties defaults = new AiEvidenceProperties.Signals(null, null, null, null, null, null, null)
                == null ? null : null;
        AiEvidenceProperties.Signals signals = new AiEvidenceProperties.Signals(
                new AiEvidenceProperties.DelegatedStatement(false, 300),
                new AiEvidenceProperties.UnrecognizedClient(false, List.of()),
                new AiEvidenceProperties.CopilotCustomization(false, List.of()),
                new AiEvidenceProperties.RevertThenPaste(false),
                new AiEvidenceProperties.LateAgentCompletion(false, Duration.ofMinutes(2)),
                new AiEvidenceProperties.AgentTestLoop(false, 5),
                new AiEvidenceProperties.SharedPrompt(false, 80));
        AiSignalService off = new AiSignalService(events, mock(AgentEditCorrelationService.class), crossStudent,
                new AiEvidenceProperties(AGENT_EDIT, null, null, signals), editPace, json);

        assertThat(defaults).isNull();
        assertThat(off.analyze(ATTEMPT)).isEmpty();
        verifyNoInteractions(events, crossStudent);
    }

    @Test
    void aLongSolutionRequestAndAnUnknownClientAreFlagged() {
        UUID request = UUID.randomUUID();
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server(request, "AI_REQUEST", 1, "{\"interactionKey\":\"k\",\"message\":\"" + "x".repeat(80)
                        + "\",\"intentLabel\":\"asks_solution\",\"client\":\"ChatGPT-Plugin\"}"),
                server(UUID.randomUUID(), "AI_REQUEST", 2, "{\"message\":\"short\",\"intentLabel\":\"asks_solution\","
                        + "\"client\":\"tpi-assistant\"}"),
                server(UUID.randomUUID(), "AI_REQUEST", 3, "{\"message\":\"" + "y".repeat(80)
                        + "\",\"intentLabel\":\"asks_solution\",\"initiator\":\"AGENT_STEP\"}")));

        List<TimelineFlag> flags = service(true).analyze(ATTEMPT);

        assertThat(flags).extracting(TimelineFlag::code)
                .containsExactlyInAnyOrder("DELEGATED_STATEMENT", "AI_REQUEST_UNRECOGNIZED_CLIENT");
        assertThat(flags.getFirst().evidenceEventIds()).containsExactly(request);
        assertThat(flags.getFirst().detail().path("note").asString("")).contains("Uncalibrated");
    }

    @Test
    void copilotFilesWrittenAfterTheTemplateWarmupAreFlaggedOncePerPath() {
        UUID early = UUID.randomUUID();
        UUID late = UUID.randomUUID();
        when(events.findFirstClientTsBySession(ATTEMPT)).thenReturn(List.of(new SessionClientStart(SESSION, T0)));
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                client(early, "FILE_CHANGED", 5, "{\"op\":\"CREATE\",\"path\":\".github/copilot-instructions.md\"}"),
                client(late, "FILE_CHANGED", 120, "{\"op\":\"MODIFY\",\"path\":\".github/Copilot-instructions.md\"}"),
                client(UUID.randomUUID(), "FILE_CHANGED", 130,
                        "{\"op\":\"MODIFY\",\"path\":\".github/copilot-instructions.md\"}"),
                client(UUID.randomUUID(), "FILE_CHANGED", 140, "{\"op\":\"MODIFY\",\"path\":\"src/Main.java\"}"),
                client(UUID.randomUUID(), "FILE_CHANGED", 150, "{\"op\":\"CREATE\",\"path\":\".github/prompts/a.md\"}")));

        List<TimelineFlag> flags = service(true).analyze(ATTEMPT);

        assertThat(flags).extracting(TimelineFlag::code).containsOnly("COPILOT_CUSTOMIZATION_IN_WORKSPACE");
        assertThat(flags).hasSize(2);
        assertThat(flags.getFirst().evidenceEventIds()).containsExactly(late);
    }

    @Test
    void undoThenPasteAndLateCompletionAreReportedFromTheAgentEdits() {
        UUID call = UUID.randomUUID();
        UUID lateCall = UUID.randomUUID();
        String hash = "sha256:" + "ab".repeat(32);
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(
                server(call, "AI_TOOL_CALL", 1, toolCall("a.java", hash, 4)),
                new AttemptEvent(lateCall, SESSION, 2, "AI_TOOL_CALL", T0.plusSeconds(1000), T0.plusSeconds(1000),
                        toolCall("b.java", "sha256:" + "cd".repeat(32), 3))));
        UUID revert = UUID.randomUUID();
        UUID paste = UUID.randomUUID();
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                client(UUID.randomUUID(), "EDITOR_INSERTION", 3, "{\"path\":\"a.java\",\"textHash\":\"" + hash + "\"}"),
                client(revert, "AGENT_EDIT_REVERTED", 60, "{\"path\":\"a.java\",\"fingerprint\":\"" + hash + "\"}"),
                client(paste, "EDITOR_PASTE", 90, "{\"file\":\"a.java\",\"textHash\":\"zz\"}"),
                new AttemptEvent(UUID.randomUUID(), SESSION, 9, "EDITOR_INSERTION", T0.plusSeconds(1001),
                        T0.plusSeconds(1001), "{\"path\":\"b.java\",\"textHash\":\"sha256:" + "cd".repeat(32) + "\"}")));
        when(events.findFrozenAt(ATTEMPT)).thenReturn(Optional.of(T0.plusSeconds(1060)));

        List<TimelineFlag> flags = service(true).analyze(ATTEMPT);

        assertThat(flags).extracting(TimelineFlag::code)
                .containsExactlyInAnyOrder("AGENT_REVERT_THEN_PASTE", "LATE_AGENT_COMPLETION");
        assertThat(flags.stream().filter(flag -> "AGENT_REVERT_THEN_PASTE".equals(flag.code())).findFirst()
                .orElseThrow().evidenceEventIds()).containsExactly(call, revert, paste);
    }

    @Test
    void lateCompletionNeedsTheFreezeToBeKnown() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(server(UUID.randomUUID(), "AI_TOOL_CALL", 1,
                toolCall("a.java", "", 4))));
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                client(UUID.randomUUID(), "FILE_CHANGED", 3, "{\"path\":\"a.java\",\"op\":\"MODIFY\","
                        + "\"linesAdded\":4}")));
        when(events.findFrozenAt(ATTEMPT)).thenReturn(Optional.empty());

        assertThat(service(true).analyze(ATTEMPT)).isEmpty();
    }

    @Test
    void aLoopOfAgentRunsIsFlaggedOnlyAtTheMinimum() {
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                client(UUID.randomUUID(), "RUN_STARTED", 1, "{\"launchedBy\":\"AGENT\"}"),
                client(UUID.randomUUID(), "RUN_STARTED", 2, "{\"launchedBy\":\"STUDENT\"}"),
                client(UUID.randomUUID(), "RUN_STARTED", 3, "{\"launchedBy\":\"AGENT\"}")));

        assertThat(service(true).analyze(ATTEMPT)).extracting(TimelineFlag::code).contains("AGENT_TEST_LOOP");

        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                client(UUID.randomUUID(), "RUN_STARTED", 1, "{\"launchedBy\":\"AGENT\"}")));
        assertThat(service(true).analyze(ATTEMPT)).extracting(TimelineFlag::code).doesNotContain("AGENT_TEST_LOOP");
    }

    @Test
    void aQuestionAnotherStudentAskedIsAFlagWithTheOtherAttemptCount() {
        UUID request = UUID.randomUUID();
        when(crossStudent.findSharedPrompts(ATTEMPT, 10)).thenReturn(List.of(
                new CrossStudentReadRepository.SharedPrompt(request, "other-1"),
                new CrossStudentReadRepository.SharedPrompt(request, "other-2")));

        List<TimelineFlag> flags = service(true).analyze(ATTEMPT);

        assertThat(flags).extracting(TimelineFlag::code).contains("SHARED_PROMPT");
        assertThat(flags.stream().filter(flag -> "SHARED_PROMPT".equals(flag.code())).findFirst().orElseThrow()
                .detail().path("otherAttempts").asInt()).isEqualTo(2);
    }

    @Test
    void invalidSettingsAreRejectedAtStartup() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AiEvidenceProperties.AgentTestLoop(true, 0));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AiEvidenceProperties.Usage(Duration.ZERO, 0.5));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AiEvidenceProperties.Usage(Duration.ofMinutes(1), 1.5));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AgentEdit(Duration.ofMinutes(1), Duration.ofSeconds(-1), Duration.ofSeconds(1)));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AiEvidenceProperties.Fragments(0));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new AiEvidenceProperties.LateAgentCompletion(true, Duration.ZERO));
    }

    private static String toolCall(String path, String fingerprint, int lines) {
        return "{\"stepId\":\"s1\",\"turnId\":\"t1\",\"toolName\":\"apply_patch\",\"path\":\"" + path
                + "\",\"patchSha256\":\"p\",\"linesAdded\":" + lines + ",\"linesRemoved\":0,\"fingerprints\":["
                + (fingerprint.isEmpty() ? "" : "\"" + fingerprint + "\"") + "],\"allowed\":true}";
    }

    private static AttemptEvent server(UUID id, String type, long seq, String payload) {
        return new AttemptEvent(id, SESSION, seq, type, T0, T0, payload);
    }

    private static AttemptEvent client(UUID id, String type, int offset, String payload) {
        return new AttemptEvent(id, SESSION, offset, type, T0.plusSeconds(offset), T0.plusSeconds(offset), payload);
    }
}
