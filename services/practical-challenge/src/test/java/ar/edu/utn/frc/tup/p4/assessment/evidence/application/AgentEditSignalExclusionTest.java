package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Provenance;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineFlag;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.EditActivityEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.SessionClientStart;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.ClipboardSignalProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EditPaceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * An AI_TOOL_CALL plus the editor events it explains classify as an agent edit, and the large-insertion and
 * sudden-completion signals no longer fire on those spans, while the same events with no tool call still flag.
 */
class AgentEditSignalExclusionTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final Instant T0 = Instant.parse("2026-11-09T12:00:00Z");
    private static final String FINGERPRINT = "sha256:" + "ab".repeat(32);
    private static final String BIG = "x".repeat(2000);

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final AgentEditCorrelationService correlation = new AgentEditCorrelationService(events,
            new AiEvidenceProperties(new AiEvidenceProperties.AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5),
                    Duration.ofSeconds(10)), null, null, null), json);
    private final UUID insertionId = UUID.randomUUID();
    private final UUID editId = UUID.randomUUID();

    private ClipboardSignalService clipboard() {
        return new ClipboardSignalService(events, mock(PasteAiCorrelationService.class),
                new EvidenceProperties(new EvidenceProperties.SignalThresholds(5000, 2000, 3, Duration.ofMinutes(5),
                        Duration.ofMinutes(5), Duration.ofMinutes(5), 0.6, 25), 100, 500, true),
                new ClipboardSignalProperties(500, Duration.ofSeconds(20), Duration.ofSeconds(60), 500, 100, 1500),
                json, correlation);
    }

    private EditPaceSignalService editPace() {
        return new EditPaceSignalService(events, new EditPaceProperties(500, Duration.ofSeconds(5),
                Duration.ofSeconds(5), 400, Duration.ofSeconds(60), 3), json, correlation);
    }

    private void givenTheEditorEvents() {
        when(events.findClipboardEvents(ATTEMPT)).thenReturn(List.of(new EditActivityEvent(insertionId, SESSION,
                T0.plusSeconds(20), "EDITOR_INSERTION", "{\"path\":\"src/Main.java\",\"insertedChars\":2000,"
                + "\"insertedLines\":60,\"textHash\":\"" + FINGERPRINT + "\",\"reason\":\"NO_KEYBOARD_PASTE\"}")));
        when(events.findFirstClientTsBySession(ATTEMPT)).thenReturn(List.of(new SessionClientStart(SESSION, T0)));
        when(events.findEditActivityEvents(ATTEMPT)).thenReturn(List.of(new EditActivityEvent(editId, SESSION,
                T0.plusSeconds(21), "FILE_CHANGED", "{\"op\":\"MODIFY\",\"path\":\"src/Main.java\",\"diff\":\"+" + BIG
                + "\"}")));
        when(events.findAgentClientEvents(ATTEMPT)).thenReturn(List.of(
                client(insertionId, 1, 20, "EDITOR_INSERTION", "{\"path\":\"src/Main.java\",\"textHash\":\""
                        + FINGERPRINT + "\"}"),
                client(editId, 2, 21, "FILE_CHANGED", "{\"op\":\"MODIFY\",\"path\":\"src/Main.java\","
                        + "\"linesAdded\":60,\"linesRemoved\":0}")));
    }

    private static AttemptEvent client(UUID id, long seq, int offset, String type, String payload) {
        return new AttemptEvent(id, SESSION, seq, type, T0.plusSeconds(offset), T0.plusSeconds(offset), payload);
    }

    private void givenTheToolCall() {
        when(events.findAiServerEvents(ATTEMPT)).thenReturn(List.of(new AttemptEvent(UUID.randomUUID(), SESSION, 1,
                "AI_TOOL_CALL", T0.plusSeconds(10), T0.plusSeconds(10), "{\"stepId\":\"step_1\",\"turnId\":\"t1\","
                + "\"toolName\":\"apply_patch\",\"path\":\"src/Main.java\",\"patchSha256\":\"p\",\"linesAdded\":60,"
                + "\"linesRemoved\":0,\"fingerprints\":[\"" + FINGERPRINT + "\"],\"allowed\":true}")));
    }

    @Test
    void withoutAToolCallTheInsertionAndTheBlockAreFlagged() {
        givenTheEditorEvents();

        assertThat(clipboard().analyze(ATTEMPT)).extracting(TimelineFlag::code).contains("LARGE_INSERTION");
        assertThat(editPace().analyze(ATTEMPT)).extracting(TimelineFlag::code).contains("SUDDEN_COMPLETION");
    }

    @Test
    void withTheToolCallTheSpanIsAnAgentEditAndNeitherSignalFires() {
        givenTheEditorEvents();
        givenTheToolCall();

        AgentEditAnalysis analysis = correlation.analyze(ATTEMPT);

        assertThat(analysis.matches()).singleElement().satisfies(match -> {
            assertThat(match.classification()).isEqualTo(Provenance.AGENT_APPLIED);
            assertThat(match.matchedInsertionSeq()).isEqualTo(1L);
            assertThat(match.call().toolCallId()).isEqualTo("step_1#1");
        });
        assertThat(analysis.recognizedEventIds()).containsExactlyInAnyOrder(insertionId, editId);
        assertThat(clipboard().analyze(ATTEMPT)).extracting(TimelineFlag::code)
                .doesNotContain("LARGE_INSERTION", "CUMULATIVE_EXTERNAL_PASTE");
        assertThat(editPace().analyze(ATTEMPT)).extracting(TimelineFlag::code).doesNotContain("SUDDEN_COMPLETION");
    }

    @Test
    void anAttemptWithoutWriteToolCallsHasNoAnalysisAndReadsNoEditorEvents() {
        assertThat(correlation.analyze(ATTEMPT)).isSameAs(AgentEditAnalysis.EMPTY);
    }
}
