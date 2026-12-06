package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.EditActivityEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EditPaceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.CodeProvenanceResponse;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The origin estimate attributes every counted edit by what happened next to it. */
class CodeProvenanceServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID SESSION = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID OTHER_SESSION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant BASE = Instant.parse("2026-10-25T10:00:00Z");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final PasteAiCorrelationService pasteAi = mock(PasteAiCorrelationService.class);
    private final EditPaceProperties properties = new EditPaceProperties(500, Duration.ofSeconds(5),
            Duration.ofSeconds(5), 400, Duration.ofSeconds(60), 3);
    private final AgentEditCorrelationService agentEdits = new AgentEditCorrelationService(events, new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties(new ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties.AgentEdit(Duration.ofMinutes(5), Duration.ofSeconds(5), Duration.ofSeconds(10)), null, null, null),
                    JsonMapper.builder().build());
    private final EditPaceSignalService editPace = new EditPaceSignalService(events, properties,
            JsonMapper.builder().build(), agentEdits);
    private final CodeProvenanceService service = new CodeProvenanceService(editPace, events, pasteAi, properties,
            JsonMapper.builder().build(), agentEdits);

    private static EditActivityEvent edit(long seconds, int chars) {
        return edit(SESSION, seconds, chars);
    }

    private static EditActivityEvent edit(UUID session, long seconds, int chars) {
        return new EditActivityEvent(UUID.randomUUID(), session, BASE.plusSeconds(seconds), "FILE_CHANGED",
                "{\"op\":\"MODIFY\",\"path\":\"A.java\",\"diff\":\"+" + "x".repeat(chars) + "\"}");
    }

    private static EditActivityEvent clipboard(String type, long seconds, String hash) {
        return clipboard(UUID.randomUUID(), SESSION, type, seconds, hash);
    }

    private static EditActivityEvent clipboard(UUID id, UUID session, String type, long seconds, String hash) {
        return new EditActivityEvent(id, session, BASE.plusSeconds(seconds), type, "{\"textHash\":\"" + hash + "\"}");
    }

    private CodeProvenanceResponse run(List<EditActivityEvent> edits, List<EditActivityEvent> clip,
            List<PasteAiCorrelationService.PasteAiMatch> ai) {
        when(events.findFirstClientTsBySession(anyString())).thenReturn(List.of(
                new AssessmentEventReadRepository.SessionClientStart(SESSION, BASE),
                new AssessmentEventReadRepository.SessionClientStart(OTHER_SESSION, BASE)));
        when(events.findEditActivityEvents(ATTEMPT)).thenReturn(edits);
        when(events.findClipboardEvents(ATTEMPT)).thenReturn(clip);
        when(pasteAi.analyze(ATTEMPT)).thenReturn(ai);
        return service.estimate(ATTEMPT);
    }

    @Test
    void attributesTypingPastesTutorSimilarTextAndLargeUnexplainedBlocks() {
        UUID aiPaste = UUID.randomUUID();
        List<EditActivityEvent> clip = List.of(clipboard("EDITOR_PASTE", 100, "outside"),
                clipboard(aiPaste, SESSION, "EDITOR_PASTE", 200, "ai"));
        PasteAiCorrelationService.PasteAiMatch match = new PasteAiCorrelationService.PasteAiMatch(
                UUID.randomUUID(), aiPaste, "k", 900, BASE, BASE, 0.9);

        CodeProvenanceResponse result = run(List.of(edit(10, 100), edit(50, 700), edit(101, 300), edit(201, 400)),
                clip, List.of(match));

        assertThat(result.estimated()).isTrue();
        assertThat(result.typedChars()).isEqualTo(100);
        assertThat(result.unexplainedChars()).isEqualTo(700);
        assertThat(result.pastedChars()).isEqualTo(300);
        assertThat(result.aiSimilarChars()).isEqualTo(400);
        assertThat(result.totalChars()).isEqualTo(1500);
    }

    @Test
    void textMovedInsideTheEditorCountsAsTypingAndAnInsertionAsPasted() {
        List<EditActivityEvent> clip = List.of(clipboard("EDITOR_COPY", 5, "same"),
                clipboard("EDITOR_PASTE", 100, "same"), clipboard("EDITOR_INSERTION", 300, "other"));

        CodeProvenanceResponse result = run(List.of(edit(101, 600), edit(301, 450)), clip, List.of());

        assertThat(result.typedChars()).isEqualTo(600);
        assertThat(result.pastedChars()).isEqualTo(450);
        assertThat(result.unexplainedChars()).isZero();
    }

    @Test
    void aPasteOfAnotherSessionOrOutsideTheWindowExplainsNothing() {
        List<EditActivityEvent> clip = List.of(clipboard(UUID.randomUUID(), OTHER_SESSION, "EDITOR_PASTE", 100, "x"),
                clipboard("EDITOR_PASTE", 200, "y"));

        CodeProvenanceResponse result = run(List.of(edit(101, 600), edit(210, 100)), clip, List.of());

        assertThat(result.unexplainedChars()).isEqualTo(600);
        assertThat(result.typedChars()).isEqualTo(100);
        assertThat(result.pastedChars()).isZero();
    }

    @Test
    void theClosestPasteWins() {
        UUID aiPaste = UUID.randomUUID();
        List<EditActivityEvent> clip = List.of(clipboard("EDITOR_PASTE", 100, "outside"),
                clipboard(aiPaste, SESSION, "EDITOR_PASTE", 103, "ai"));
        PasteAiCorrelationService.PasteAiMatch match = new PasteAiCorrelationService.PasteAiMatch(
                UUID.randomUUID(), aiPaste, "k", 900, BASE, BASE, 0.9);

        CodeProvenanceResponse result = run(List.of(edit(102, 300), edit(98, 200)), clip, List.of(match));

        assertThat(result.aiSimilarChars()).isEqualTo(300);
        assertThat(result.pastedChars()).isEqualTo(200);
    }

    @Test
    void anUnreadableClipboardPayloadIsAnOutsideAnchorWithoutAHash() {
        EditActivityEvent broken = new EditActivityEvent(UUID.randomUUID(), SESSION, BASE.plusSeconds(100),
                "EDITOR_PASTE", "not json");

        CodeProvenanceResponse result = run(List.of(edit(101, 300)), List.of(broken), List.of());

        assertThat(result.pastedChars()).isEqualTo(300);
    }

    @Test
    void anAttemptWithNoEditsEstimatesZero() {
        CodeProvenanceResponse result = run(List.of(), List.of(), List.of());

        assertThat(result.totalChars()).isZero();
        assertThat(result.estimated()).isTrue();
    }
}
