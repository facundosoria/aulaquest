package ar.edu.utn.frc.tup.p4.assistant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The {@code apply_patch} shape the desktop extension sends ({@code tools.mjs}): {@code {path, patch}} with the hunks
 * its parser reads ({@code patch.mjs}): unified diff {@code @@ -a,b +c,d @@} headers, loosely spaced, or V4A bare
 * {@code @@} / {@code @@ <context>} ones, with or without a {@code *** Begin Patch} envelope. The target is
 * {@code path}; any file header must name that same safe file.
 */
class AssistantUnifiedDiffPatchTest {

    private static final String TOOL = "apply_patch";
    private static final String TARGET = "src/main/java/ar/edu/utn/frc/tup/Sum.java";
    private static final String HUNKS = """
            @@ -3,5 +3,9 @@ public class Sum {
                 public int sum(Map<String, Integer> values) {
            -        return 0;
            +        int total = 0;
            +        for (var entry : values.entrySet()) {
            +            total += entry.getValue();
            +        }
            +        return total;
                 }
             }
            """;

    private static String args(String path, String patch) {
        Map<String, String> args = new LinkedHashMap<>();
        args.put("path", path);
        args.put("patch", patch);
        return AssistantKit.JSON.writeValueAsString(args);
    }

    private static String headers(String oldName, String newName) {
        return "--- " + oldName + "\n+++ " + newName + "\n";
    }

    private static AssistantKit run(String arguments) {
        AssistantKit kit = AssistantKit.of("AGENT");
        kit.llm.toolCall(TOOL, arguments);
        kit.service.complete(kit.principal, UUID.randomUUID(), UUID.randomUUID(), AssistantKit.body("fix", TOOL));
        return kit;
    }

    private static JsonNode lastAnswerCalls(AssistantKit kit, String arguments) {
        kit.llm.toolCall(TOOL, arguments);
        JsonNode answer = AssistantKit.JSON.readTree(kit.service.complete(kit.principal, UUID.randomUUID(),
                UUID.randomUUID(), AssistantKit.body("fix", TOOL)));
        return answer.get("choices").get(0).get("message").get("tool_calls");
    }

    @Test
    void theDesktopPatchIsAllowedAndItsEvidenceKeepsThePathLinesAndFingerprint() {
        AssistantKit kit = AssistantKit.of("AGENT");
        String arguments = args(TARGET, headers("a/" + TARGET, "b/" + TARGET) + HUNKS);

        JsonNode calls = lastAnswerCalls(kit, arguments);

        assertThat(calls).hasSize(1);
        assertThat(calls.get(0).get("function").get("arguments").asString()).isEqualTo(arguments);
        JsonNode payload = kit.first("AI_TOOL_CALL").payload();
        assertThat(payload.get("allowed").asBoolean()).isTrue();
        assertThat(payload.get("toolName").asString()).isEqualTo(TOOL);
        assertThat(payload.get("path").asString()).isEqualTo(TARGET);
        assertThat(payload.get("linesAdded").asInt()).isEqualTo(5);
        assertThat(payload.get("linesRemoved").asInt()).isEqualTo(1);
        assertThat(payload.get("patchSha256").asString()).hasSize(64);
        assertThat(payload.get("fingerprints")).hasSize(1);
        assertThat(kit.types()).doesNotContain("AI_POLICY_DENIED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "plain", "dot", "new-file", "timestamp", "crlf"})
    void theOtherHeaderFormsOfTheSameFileAreAllowed(String form) {
        String patch = switch (form) {
            case "none" -> HUNKS;
            case "plain" -> headers(TARGET, TARGET) + HUNKS;
            case "dot" -> headers("./" + TARGET, "./" + TARGET) + HUNKS;
            case "new-file" -> headers("/dev/null", "b/" + TARGET) + "@@ -0,0 +1,1 @@\n+class Sum {}\n";
            case "timestamp" -> headers("a/" + TARGET + "\t2026-11-10 10:00:00", "b/" + TARGET) + HUNKS;
            default -> (headers("a/" + TARGET, "b/" + TARGET) + HUNKS).replace("\n", "\r\n");
        };

        AssistantKit kit = run(args(TARGET, patch));

        assertThat(kit.first("AI_TOOL_CALL").payload().get("allowed").asBoolean()).as(form).isTrue();
        assertThat(kit.first("AI_TOOL_CALL").payload().get("path").asString()).isEqualTo(TARGET);
    }

    @Test
    void aRemovedLineThatStartsWithTwoDashesIsNotReadAsAHeader() {
        String patch = headers("a/db/init.sql", "b/db/init.sql") + "@@ -1,2 +1,2 @@\n--- old comment\n"
                + "+-- new comment\n SELECT 1;\n";

        AssistantKit kit = run(args("db/init.sql", patch));

        assertThat(kit.first("AI_TOOL_CALL").payload().get("allowed").asBoolean()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"bare", "context", "context-closed", "begin-patch", "begin-patch-update"})
    void theV4AHunksThatTheDesktopAppliesAreAllowed(String form) {
        String body = "-    color: red;\n+    color: blue;\n }\n";
        String patch = switch (form) {
            case "bare" -> "@@\n" + body;
            case "context" -> "@@ body {\n" + body;
            case "context-closed" -> "@@ body { @@\n" + body;
            case "begin-patch" -> "*** Begin Patch\n@@\n" + body + "*** End Patch\n";
            default -> "*** Begin Patch\n*** Update File: frontend/src/style.css\n@@ body {\n" + body
                    + "*** End Patch\n";
        };

        AssistantKit kit = run(args("frontend/src/style.css", patch));

        assertThat(kit.first("AI_TOOL_CALL").payload().get("allowed").asBoolean()).as(form).isTrue();
        assertThat(kit.first("AI_TOOL_CALL").payload().get("path").asString()).isEqualTo("frontend/src/style.css");
        assertThat(kit.first("AI_TOOL_CALL").payload().get("linesAdded").asInt()).isEqualTo(1);
        assertThat(kit.types()).doesNotContain("AI_POLICY_DENIED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"@@ -3,5 +3,9 @@", "@@-3,5 +3,9@@", "@@ -3 +3 @@", "@@  -3,5   +3,9  @@ public class Sum {"})
    void theNumberedHeaderIsReadWithTheSpacingTheDesktopAccepts(String header) {
        String patch = HUNKS.replace("@@ -3,5 +3,9 @@ public class Sum {", header);

        AssistantKit kit = run(args(TARGET, patch));

        assertThat(kit.first("AI_TOOL_CALL").payload().get("allowed").asBoolean()).as(header).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {".env", "../outside/style.css", ".git/config"})
    void aV4APatchKeepsTheTargetChecks(String target) {
        assertDenied(run(args(target, "@@\n-a\n+b\n")), target);
    }

    @Test
    void aV4AHeaderAfterTheFirstHunkStillChecksTheFileHeaders() {
        String patch = "@@\n-a\n+b\n" + headers("a/.git/config", "b/.git/config") + "@@\n-c\n+d\n";

        assertDenied(run(args(TARGET, patch)), "header after a V4A hunk");
    }

    @ParameterizedTest
    @ValueSource(strings = {"frontend/index.html", ".env", "../frontend/src/style.css"})
    void anEnvelopeMustNameTheFileOfThePathMember(String path) {
        String patch = "*** Begin Patch\n*** Update File: frontend/src/style.css\n@@\n-a\n+b\n*** End Patch\n";

        assertDenied(run(args(path, patch)), path);
    }

    @ParameterizedTest
    @ValueSource(strings = {"*** Begin Patch\n-a\n+b\n*** End Patch\n", "@@@\n-a\n+b\n", "@@x\n-a\n+b\n"})
    void aPatchWhoseOnlyHeaderTheDesktopWouldNotReadIsDenied(String patch) {
        assertDenied(run(args(TARGET, patch)), patch);
    }

    @ParameterizedTest
    @ValueSource(strings = {"src/Other.java", ".git/config", ".env", ".github/agents/reviewer.agent.md",
        "prompts/fix.prompt.md", "../outside/Sum.java", "/etc/passwd"})
    void aHeaderThatNamesAnotherOrAForbiddenFileIsDenied(String header) {
        AssistantKit kit = run(args(TARGET, headers("a/" + header, "b/" + header) + HUNKS));

        assertDenied(kit, header);
    }

    @Test
    void aSecondFileHeaderAfterTheFirstHunkIsChecked() {
        String patch = headers("a/" + TARGET, "b/" + TARGET) + HUNKS
                + headers("a/.git/hooks/pre-commit", "b/.git/hooks/pre-commit") + "@@ -1 +1 @@\n-a\n+b\n";

        assertDenied(run(args(TARGET, patch)), "second header");
    }

    @ParameterizedTest
    @ValueSource(strings = {".git/config", ".env", "../Sum.java", ".github/copilot-instructions.md", "/tmp/x"})
    void aForbiddenTargetIsDeniedEvenWithoutHeaders(String target) {
        assertDenied(run(args(target, HUNKS)), target);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "just some text", "--- a/x\n+++ b/x\n-a\n+b\n"})
    void anEmptyOrHunklessPatchIsDenied(String patch) {
        assertDenied(run(args(TARGET, patch)), "patch <" + patch + ">");
    }

    @Test
    void aPatchWithoutATargetIsDenied() {
        AssistantKit kit = run(AssistantKit.JSON.writeValueAsString(Map.of("patch", HUNKS)));

        assertDenied(kit, "no path");
    }

    private static void assertDenied(AssistantKit kit, String description) {
        assertThat(kit.first("AI_TOOL_CALL").payload().get("allowed").asBoolean()).as(description).isFalse();
        assertThat(kit.first("AI_POLICY_DENIED").payload().get("reason").asString()).as(description)
                .isEqualTo("ARGUMENT_REJECTED");
    }
}
