package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistancePolicy;
import ar.edu.utn.frc.tup.p4.assistant.application.ContextSanitizer;
import ar.edu.utn.frc.tup.p4.assistant.application.OpenAiRequestParser;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantException;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantMessage;
import ar.edu.utn.frc.tup.p4.assistant.domain.AssistantRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParserAndSanitizerTest {

    private final OpenAiRequestParser parser = new OpenAiRequestParser(AssistantKit.JSON);
    private final AssistancePolicy policy = new AssistancePolicy(AssistantKit.properties(false, false, 1000),
            AssistantKit.JSON);
    private final ContextSanitizer sanitizer = new ContextSanitizer(AssistantKit.properties(false, false, 1000),
            policy);

    @Test
    void parsesTheOpenAiSubsetAndIgnoresTheRest() {
        AssistantRequest request = parser.parse("{\"model\":\"tpi-assistant\",\"stream\":true,\"temperature\":2,"
                + "\"messages\":[{\"role\":\"developer\",\"content\":\"rules\"},{\"role\":\"user\",\"content\":["
                + "{\"type\":\"text\",\"text\":\"a\"},{\"type\":\"text\",\"text\":\"b\"}]},{\"role\":\"assistant\","
                + "\"content\":null,\"tool_calls\":[{\"id\":\"c1\"}]},{\"role\":\"tool\",\"tool_call_id\":\"c1\","
                + "\"content\":\"ok\"}],\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"read_file\"}}]}");

        assertThat(request.stream()).isTrue();
        assertThat(request.model()).isEqualTo("tpi-assistant");
        assertThat(request.messages()).extracting(AssistantMessage::role)
                .containsExactly("system", "user", "assistant", "tool");
        assertThat(request.messages().get(1).content()).isEqualTo("a\nb");
        assertThat(request.messages().get(2).toolCalls()).hasSize(1);
        assertThat(request.messages().get(3).toolCallId()).isEqualTo("c1");
        assertThat(request.tools()).extracting(tool -> tool.name()).containsExactly("read_file");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not json", "[]", "{}", "{\"messages\":[]}", "{\"messages\":[{\"content\":\"x\"}]}",
        "{\"messages\":[{\"role\":\"wizard\",\"content\":\"x\"}]}",
        "{\"messages\":[{\"role\":\"user\",\"content\":5}]}",
        "{\"stream\":\"yes\",\"messages\":[{\"role\":\"user\",\"content\":\"x\"}]}",
        "{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}],\"tools\":{}}",
        "{\"messages\":[{\"role\":\"user\",\"content\":\"x\"}],\"tools\":[{\"function\":{}}]}"})
    void aMalformedRequestIsInvalid(String body) {
        assertThatThrownBy(() -> parser.parse(body)).isInstanceOfSatisfying(AssistantException.class, failure -> {
            assertThat(failure.status()).isEqualTo(400);
            assertThat(failure.slug()).isEqualTo("ai-request-invalid");
        });
    }

    @Test
    void e05TheReferenceSolutionAndSecretsNeverReachTheModel() {
        String reference = "int total = 0; for (var e : map.entrySet()) { total += e.getValue(); } return total;";
        List<AssistantMessage> in = List.of(
                new AssistantMessage("user", "my attempt: int total = 0;\n for (var e : map.entrySet()) {\n"
                        + " total += e.getValue(); } return total; and api_key = sk-abcdef123456 "
                        + "Bearer abcdefghijklmnopqrstuvwxyz0123", null, null));

        ContextSanitizer.Sanitized out = sanitizer.sanitize(AiPolicy.ASSISTED, "prompt", in, reference);

        String sent = out.messages().get(1).content();
        assertThat(sent).doesNotContain("entrySet").doesNotContain("sk-abcdef123456")
                .doesNotContain("abcdefghijklmnopqrstuvwxyz0123").contains("[REDACTED]");
    }

    @Test
    void removingTheReferenceKeepsTheRestOfTheMessageByteForByte() {
        String reference = "int total = 0; for (var e : map.entrySet()) { total += e.getValue(); }";
        String before = "Why does this fail?\n\n```java\nclass Sum {\n    int sum(Map<String, Integer> map) {\n"
                + "        int  count  =  1;\n\t\tif (map.isEmpty()) {\n            return 0;\n        }\n";
        String copied = "        int total = 0;\n        for (var e : map.entrySet()) {\n"
                + "            total += e.getValue();\n        }";
        String after = "\n        return  total;\n    }\n}\n```\n  trailing   spaces  ";
        List<AssistantMessage> in = List.of(new AssistantMessage("user", before + copied + after, null, null));

        String sent = sanitizer.sanitize(AiPolicy.ASSISTED, "prompt", in, reference).messages().get(1).content();

        assertThat(sent).isEqualTo(before + "        [REDACTED]" + after);
    }

    @Test
    void aMessageWithoutTheReferenceIsNotReformatted() {
        String reference = "int total = 0; for (var e : map.entrySet()) { total += e.getValue(); }";
        String code = "class A {\n    void a() {\n\t\tint  x  =  1;\n    }\n}\n";
        List<AssistantMessage> in = List.of(new AssistantMessage("user", code, null, null));

        String sent = sanitizer.sanitize(AiPolicy.ASSISTED, "prompt", in, reference).messages().get(1).content();

        assertThat(sent).isEqualTo(code);
    }

    @Test
    void attachmentsOutsideTheProjectOrWithCredentialsAreDroppedAndTheRestIsReportedByHash() {
        String text = "<attachment filePath=\"src/A.java\">class A {}</attachment>"
                + "<attachment filePath=\".git/config\">[remote]</attachment>"
                + "<attachment filePath=\"../x/.env\">KEY=1</attachment>"
                + "<attachment filePath=\"tests/hidden/T.java\">secret test</attachment>";

        ContextSanitizer.Sanitized out = sanitizer.sanitize(AiPolicy.ASSISTED, "p",
                List.of(new AssistantMessage("user", text, null, null)), null);

        assertThat(out.messages().get(1).content()).contains("class A {}").doesNotContain("[remote]")
                .doesNotContain("KEY=1").doesNotContain("secret test");
        assertThat(out.contextFiles()).hasSize(1);
        assertThat(out.contextFiles().get(0).path()).isEqualTo("src/A.java");
        assertThat(out.contextFiles().get(0).sha256()).isEqualTo(ContextSanitizer.sha256("class A {}"));
    }

    @Test
    void aSocraticStepGetsNoAttachedCode() {
        ContextSanitizer.Sanitized out = sanitizer.sanitize(AiPolicy.SOCRATIC_TUTOR, "p", List.of(
                new AssistantMessage("user", "<attachment filePath=\"src/A.java\">class A {}</attachment> why?",
                        null, null)), null);

        assertThat(out.messages().get(1).content()).doesNotContain("class A").contains("why?");
        assertThat(out.contextFiles()).isEmpty();
    }

    @Test
    void longMessagesAreCutAndOldOnesAreDroppedToFitTheBudget() {
        String big = "x".repeat(5000);
        List<AssistantMessage> in = List.of(new AssistantMessage("user", big, null, null),
                new AssistantMessage("assistant", "short", null, null), new AssistantMessage("user", "last", null,
                        null));

        ContextSanitizer.Sanitized out = sanitizer.sanitize(AiPolicy.ASSISTED, "p", in, null);

        assertThat(out.messages().get(0).role()).isEqualTo("system");
        assertThat(out.messages().get(out.messages().size() - 1).content()).isEqualTo("last");
        assertThat(out.messages()).allSatisfy(message -> assertThat(message.content().length())
                .isLessThanOrEqualTo(60000));
    }

    @Test
    void safePathRules() {
        assertThat(policy.safePath("src/Main.java")).isTrue();
        assertThat(policy.safePath(".")).isTrue();
        assertThat(policy.safePath("a\\b\\C.java")).isTrue();
        for (String bad : new String[] {"", "/etc/passwd", "C:\\x", "~/x", "../x", "a/../../x", ".git/HEAD",
            "src/.GIT/x", ".env", "config/.env.local", "id_rsa", "keys/server.pem", ".ssh/id", "tests/hidden/a"}) {
            assertThat(policy.safePath(bad)).as(bad).isFalse();
        }
        assertThat(policy.safePath(null)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {".github/agents/reviewer.agent.md", ".github/agents/notes.txt", ".github/agents/",
        ".GitHub/Agents/x.md", "sub/.github/agents/a.md", ".github/instructions/java.instructions.md",
        ".github/copilot-instructions.md", ".github\\copilot-instructions.md", "docs/helper.agent.md",
        "src/fix.PROMPT.md", "x.prompt.md"})
    void filesThatSteerACodingAgentAreNeverSafe(String path) {
        assertThat(policy.safePath(path)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {".github", ".github/workflows/ci.yml", ".github/README.md", "docs/agent.md",
        "src/prompt.java", "agents/Agent.java", "instructions/README.md"})
    void otherFilesNamedLikeAgentsOrPromptsStaySafe(String path) {
        assertThat(policy.safePath(path)).isTrue();
    }
}
