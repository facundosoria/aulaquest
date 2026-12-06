package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Basis;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.ClientEvent;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Match;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.Provenance;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.AgentEditAnalysis.ToolCall;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The four scenarios (keep, modify, undo, undo then paste), the plan B events and the content fallback. */
class AgentEditAnalyzerTest {

    private static final Instant T0 = Instant.parse("2026-11-09T12:00:00Z");
    private static final UUID SESSION = UUID.randomUUID();
    private static final String FILE = "src/Main.java";
    private static final String HASH = "sha256:" + "ab".repeat(32);
    private static final AiEvidenceProperties.AgentEdit PROPS = new AiEvidenceProperties.AgentEdit(
            Duration.ofMinutes(5), Duration.ofSeconds(5), Duration.ofSeconds(10));
    private long seq;

    @Test
    void keepingAnInsertionTheCallExplainsIsAgentApplied() {
        ClientEvent insertion = event("EDITOR_INSERTION", 20, FILE, "", 0, HASH);

        AgentEditAnalysis result = AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, true)), List.of(insertion),
                PROPS);

        Match match = result.matches().getFirst();
        assertThat(match.classification()).isEqualTo(Provenance.AGENT_APPLIED);
        assertThat(match.basis()).isEqualTo(Basis.CONTENT_CORRELATION);
        assertThat(match.matchedInsertionSeq()).isEqualTo(insertion.seq());
        assertThat(result.recognizedEventIds()).contains(insertion.eventId());
    }

    @Test
    void changingTheAppliedTextLaterIsAppliedThenEdited() {
        ClientEvent insertion = event("EDITOR_INSERTION", 20, FILE, "", 0, HASH);
        ClientEvent typing = event("FILE_CHANGED", 120, FILE, "MODIFY", 2, "");

        AgentEditAnalysis result = AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, true)),
                List.of(insertion, typing), PROPS);

        assertThat(result.matches().getFirst().classification()).isEqualTo(Provenance.AGENT_APPLIED_THEN_EDITED);
        assertThat(result.recognizedEventIds()).doesNotContain(typing.eventId());
    }

    @Test
    void undoingTheEditDiscardsIt() {
        ClientEvent insertion = event("EDITOR_INSERTION", 20, FILE, "", 0, HASH);
        ClientEvent revert = event("AGENT_EDIT_REVERTED", 60, FILE, "", 0, HASH);

        Match match = AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, true)), List.of(insertion, revert), PROPS)
                .matches().getFirst();

        assertThat(match.classification()).isEqualTo(Provenance.DISCARDED);
        assertThat(match.revertEventId()).isEqualTo(revert.eventId());
        assertThat(match.pastedAfterRevert()).isFalse();
    }

    @Test
    void undoingAndThenPastingOutsideTextIsReported() {
        ClientEvent insertion = event("EDITOR_INSERTION", 20, FILE, "", 0, HASH);
        ClientEvent revert = event("AGENT_EDIT_REVERTED", 60, FILE, "", 0, HASH);
        ClientEvent paste = event("EDITOR_PASTE", 90, FILE, "", 0, "other");

        Match match = AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, true)),
                List.of(insertion, revert, paste), PROPS).matches().getFirst();

        assertThat(match.classification()).isEqualTo(Provenance.DISCARDED);
        assertThat(match.pastedAfterRevert()).isTrue();
        assertThat(match.pasteAfterRevertEventId()).isEqualTo(paste.eventId());
    }

    @Test
    void aDeniedCallIsDiscardedAndAnUnmatchedOneUnknown() {
        assertThat(AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, false)), List.of(), PROPS).matches()
                .getFirst().classification()).isEqualTo(Provenance.DISCARDED);
        assertThat(AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, true)), List.of(), PROPS).matches()
                .getFirst().classification()).isEqualTo(Provenance.UNKNOWN);
    }

    @Test
    void anInsertionOfAnotherFileOrFingerprintOrOutsideTheWindowIsNotTheAgents() {
        List<ClientEvent> others = List.of(event("EDITOR_INSERTION", 20, "src/Other.java", "", 0, HASH),
                event("EDITOR_INSERTION", 25, FILE, "", 0, "sha256:" + "cd".repeat(32)),
                event("EDITOR_INSERTION", 4000, FILE, "", 0, HASH));

        AgentEditAnalysis result = AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, true)), others, PROPS);

        assertThat(result.matches().getFirst().classification()).isEqualTo(Provenance.UNKNOWN);
        assertThat(result.recognizedEventIds()).isEmpty();
    }

    @Test
    void anEditWithNoInsertionIsRecognizedWhenItFitsThePatch() {
        ClientEvent small = event("FILE_CHANGED", 15, FILE, "MODIFY", 4, "");
        ClientEvent tooBig = event("FILE_CHANGED", 40, FILE, "MODIFY", 40, "");

        AgentEditAnalysis result = AgentEditAnalyzer.analyze(List.of(call("c1", 0, "", true)),
                List.of(small, tooBig), PROPS);

        assertThat(result.recognizedEventIds()).containsExactly(small.eventId());
        // the bigger edit that follows is the student's own work on top of the agent's
        assertThat(result.matches().getFirst().classification()).isEqualTo(Provenance.AGENT_APPLIED_THEN_EDITED);
    }

    @Test
    void anAcceptedProposalIsAppliedAndAModifiedOneIsThenEditedAndARejectedOneDiscarded() {
        for (String[] row : new String[][] {{"ACCEPTED", "AGENT_APPLIED"}, {"MODIFIED", "AGENT_APPLIED_THEN_EDITED"},
            {"REJECTED", "DISCARDED"}}) {
            ClientEvent proposed = resolution("AGENT_EDIT_PROPOSED", 5, null);
            ClientEvent resolved = resolution("AGENT_EDIT_RESOLVED", 30, row[0]);
            ClientEvent applied = event("FILE_CHANGED", 31, FILE, "MODIFY", 4, "");

            AgentEditAnalysis result = AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, true)),
                    List.of(proposed, resolved, applied), PROPS);

            assertThat(result.matches().getFirst().classification()).hasToString(row[1]);
            assertThat(result.matches().getFirst().basis()).isEqualTo(Basis.RESOLUTION_EVENTS);
            assertThat(result.recognizedEventIds().contains(applied.eventId())).isEqualTo(!"REJECTED".equals(row[0]));
        }
    }

    @Test
    void aProposalWithoutResolutionIsUnknownAndTheResolutionWinsOverContent() {
        ClientEvent proposed = resolution("AGENT_EDIT_PROPOSED", 5, null);

        assertThat(AgentEditAnalyzer.analyze(List.of(call("c1", 0, HASH, true)), List.of(proposed), PROPS).matches()
                .getFirst().classification()).isEqualTo(Provenance.UNKNOWN);
    }

    @Test
    void aProposalIsFoundByPatchHashWhenTheCallIdDiffers() {
        ClientEvent proposed = new ClientEvent(UUID.randomUUID(), SESSION, ++seq, T0.plusSeconds(5),
                "AGENT_EDIT_PROPOSED", FILE, "", 0, 0, "", "turn-1", "other-id", HASH.substring(7), null);
        ToolCall call = new ToolCall(UUID.randomUUID(), SESSION, T0, "step-1", "turn-1", "c1", "apply_patch", FILE,
                HASH.substring(7), 4, 0, List.of(), true, "EDIT", "");

        assertThat(AgentEditAnalyzer.analyze(List.of(call), List.of(proposed), PROPS).matches().getFirst().basis())
                .isEqualTo(Basis.RESOLUTION_EVENTS);
    }

    @Test
    void aCallTheEditorNeverProposedDoesNotTakeTheChangeALaterAcceptedProposalWrote() {
        // Attempt ce12ccd8: the agent first sent a whole-file patch the editor could not apply, then a patch it
        // proposed and the student accepted. The file change is the second call's.
        ToolCall unproposed = new ToolCall(UUID.randomUUID(), SESSION, T0, "step-1", "turn-1", "c-full",
                "apply_patch", FILE, "full", 0, 0, List.of(), true, "EDIT", "");
        ToolCall accepted = new ToolCall(UUID.randomUUID(), SESSION, T0.plusSeconds(9), "step-2", "turn-1", "c-ok",
                "apply_patch", FILE, "patch", 85, 4, List.of(), true, "EDIT", "");
        ClientEvent proposed = new ClientEvent(UUID.randomUUID(), SESSION, ++seq, T0.plusSeconds(10),
                "AGENT_EDIT_PROPOSED", FILE, "", 0, 0, "", "turn-1", "c-ok", null, null);
        ClientEvent resolved = new ClientEvent(UUID.randomUUID(), SESSION, ++seq, T0.plusSeconds(14),
                "AGENT_EDIT_RESOLVED", FILE, "", 0, 0, "", "turn-1", "c-ok", null, "ACCEPTED");
        ClientEvent written = event("FILE_CHANGED", 14, FILE, "MODIFY", 85, "");

        AgentEditAnalysis result = AgentEditAnalyzer.analyze(List.of(unproposed, accepted),
                List.of(proposed, resolved, written), PROPS);

        assertThat(result.matches()).extracting(match -> match.call().toolCallId()).containsExactly("c-full", "c-ok");
        Match first = result.matches().getFirst();
        Match second = result.matches().get(1);
        assertThat(first.classification()).isEqualTo(Provenance.UNKNOWN);
        assertThat(first.appliedEventId()).isNull();
        assertThat(second.classification()).isEqualTo(Provenance.AGENT_APPLIED);
        assertThat(second.appliedEventId()).isEqualTo(written.eventId());
    }

    @Test
    void readOnlyToolsAreNotEditsAndPathsAreCompared() {
        ToolCall read = new ToolCall(UUID.randomUUID(), SESSION, T0, "s", "t", "r1", "read_file", FILE, "", 0, 0,
                List.of(), true, "READ", "");

        assertThat(AgentEditAnalyzer.analyze(List.of(read), List.of(), PROPS).matches()).isEmpty();
        assertThat(AgentEditAnalyzer.isWriteTool("create_file")).isTrue();
        assertThat(AgentEditAnalyzer.isWriteTool(null)).isFalse();
        assertThat(AgentEditAnalyzer.normalize(".\\Src\\Main.java")).isEqualTo("src/main.java");
        assertThat(AgentEditAnalyzer.normalize(null)).isEmpty();
    }

    private ToolCall call(String id, int offsetSeconds, String fingerprint, boolean allowed) {
        return new ToolCall(UUID.randomUUID(), SESSION, T0.plusSeconds(offsetSeconds), "step-1", "turn-1", id,
                "apply_patch", FILE, "patch", 6, 1, fingerprint.isEmpty() ? List.of() : List.of(fingerprint),
                allowed, "EDIT", "");
    }

    private ClientEvent event(String type, int offsetSeconds, String path, String op, int linesAdded, String hash) {
        int added = linesAdded == 0 && "FILE_CHANGED".equals(type) ? 1 : linesAdded;
        return new ClientEvent(UUID.randomUUID(), SESSION, ++seq, T0.plusSeconds(offsetSeconds), type, path, op, added,
                0, hash, null, null, null, null);
    }

    private ClientEvent resolution(String type, int offsetSeconds, String resolution) {
        return new ClientEvent(UUID.randomUUID(), SESSION, ++seq, T0.plusSeconds(offsetSeconds), type, FILE, "", 0, 0,
                "", "turn-1", "c1", HASH.substring(7), resolution);
    }
}
