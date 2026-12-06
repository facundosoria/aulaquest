package ar.edu.utn.frc.tup.p4.assistant.application;

import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantStepStore;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The tool calls and the end of a turn carry only the facts that apply to them. */
class AssistantEvidenceTest {

    private static final UUID SESSION = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID TURN = UUID.fromString("20000000-0000-0000-0000-000000000002");
    private static final Instant START = Instant.parse("2026-11-13T22:00:00Z");

    private final List<ObjectNode> recorded = new ArrayList<>();
    private final AssistantEvidence evidence = new AssistantEvidence((sessionId, type, payload) -> recorded.add(payload));

    private static AssistantEvidence.ToolEvidence tool(String name, String path, String command) {
        return new AssistantEvidence.ToolEvidence("call_1", name, path, null, 0, 0, List.of(), null, false, command);
    }

    @Test
    void readToolCallCarriesOnlyItsFields() {
        evidence.toolCall(SESSION, "step_1", TURN, tool("read_file", "src/A.java", null), true);

        assertThat(recorded.getFirst().propertyNames())
                .containsExactlyInAnyOrder("stepId", "turnId", "toolCallId", "toolName", "kind", "allowed", "path");
        assertThat(recorded.getFirst().get("kind").asString()).isEqualTo("READ");
    }

    @Test
    void listToolCallCarriesItsFolder() {
        evidence.toolCall(SESSION, "step_1", TURN, tool("list_dir", "src", null), true);

        assertThat(recorded.getFirst().get("kind").asString()).isEqualTo("LIST");
        assertThat(recorded.getFirst().get("path").asString()).isEqualTo("src");
    }

    @Test
    void editToolCallCarriesThePatchFacts() {
        var edit = new AssistantEvidence.ToolEvidence("call_2", "apply_patch", "src/A.java", "abc", 3, 1,
                List.of("sha256:f"), "diff", true, null);

        evidence.toolCall(SESSION, "step_1", TURN, edit, false);

        var payload = recorded.getFirst();
        assertThat(payload.get("kind").asString()).isEqualTo("EDIT");
        assertThat(payload.get("allowed").asBoolean()).isFalse();
        assertThat(payload.get("patchSha256").asString()).isEqualTo("abc");
        assertThat(payload.get("linesAdded").asInt()).isEqualTo(3);
        assertThat(payload.get("linesRemoved").asInt()).isEqualTo(1);
        assertThat(payload.get("fingerprints")).hasSize(1);
        assertThat(payload.get("patchTruncated").asBoolean()).isTrue();
        assertThat(payload.has("command")).isFalse();
    }

    @Test
    void commandToolCallCarriesTheCommand() {
        evidence.toolCall(SESSION, "step_1", TURN, tool("run_in_terminal", null, "tpi-run test"), true);

        assertThat(recorded.getFirst().propertyNames())
                .containsExactlyInAnyOrder("stepId", "turnId", "toolCallId", "toolName", "kind", "allowed", "command");
        assertThat(recorded.getFirst().get("kind").asString()).isEqualTo("COMMAND");
    }

    @Test
    void otherToolCallCarriesNothingBesidesItsName() {
        evidence.toolCall(SESSION, "step_1", null, new AssistantEvidence.ToolEvidence(null, "search", null, null, 0, 0,
                List.of(), null, false, null), true);

        assertThat(recorded.getFirst().propertyNames())
                .containsExactlyInAnyOrder("stepId", "toolName", "kind", "allowed");
        assertThat(recorded.getFirst().get("kind").asString()).isEqualTo("OTHER");
    }

    @Test
    void kindOfNamesEveryTool() {
        assertThat(AssistantEvidence.kindOf("create_file")).isEqualTo("EDIT");
        assertThat(AssistantEvidence.kindOf(null)).isEqualTo("OTHER");
    }

    @Test
    void aFinishedTurnOmitsTheCachedTokensWhenThereAreNone() {
        var turn = new AssistantStepStore.Turn(2, 30, 1, START, "end", 20, 10, 0);
        var cached = new AssistantStepStore.Turn(2, 30, 1, START, "end", 20, 10, 5);

        evidence.turnFinished(SESSION, TURN, turn, START.plusSeconds(2), "end");
        evidence.turnFinished(SESSION, TURN, cached, START.plusSeconds(2), "end");

        assertThat(recorded.get(0).has("cachedTokens")).isFalse();
        assertThat(recorded.get(0).get("durationMs").asLong()).isEqualTo(2000);
        assertThat(recorded.get(1).get("cachedTokens").asLong()).isEqualTo(5);
    }
}
