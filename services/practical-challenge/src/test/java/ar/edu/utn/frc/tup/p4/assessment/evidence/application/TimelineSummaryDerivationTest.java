package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/** One summary line per known type, and a safe fallback for an unknown one (CON-100 to CON-111). */
class TimelineSummaryDerivationTest {

    private final TimelineSummaryDerivation derivation =
            new TimelineSummaryDerivation(JsonMapper.builder().build());

    @Test
    void summarizesAFileChange() {
        String payload = "{\"path\":\"src/A.java\",\"op\":\"MODIFY\",\"linesAdded\":3,\"linesRemoved\":1}";

        assertThat(derivation.summarize("FILE_CHANGED", payload)).isEqualTo("MODIFY src/A.java (+3/-1)");
    }

    @Test
    void summarizesAPush() {
        String payload = "{\"ref\":\"main\",\"commitCount\":2,\"addedLines\":10,\"removedLines\":4}";

        assertThat(derivation.summarize("GIT_PUSH_ACCEPTED", payload))
                .isEqualTo("Push main (2 commits, +10/-4)");
    }

    @Test
    void neverLeaksTheAiMessageText() {
        String payload = "{\"interactionKey\":\"k-1\",\"state\":\"completed\",\"message\":\"SECRET\"}";

        assertThat(derivation.summarize("AI_RESPONSE", payload)).doesNotContain("SECRET");
    }

    @Test
    void summarizesAnAiRejection() {
        String payload = "{\"interactionKey\":\"k-1\",\"reasonCode\":\"LIMIT\"}";

        assertThat(derivation.summarize("AI_REJECTED", payload)).isEqualTo("AI rejected (LIMIT)");
    }

    @Test
    void fallsBackToTheRawTypeWhenUnknown() {
        assertThat(derivation.summarize("SOME_FUTURE_TYPE", "{}")).isEqualTo("SOME_FUTURE_TYPE");
    }

    @Test
    void marksAnErasedPayload() {
        String payload = "{\"erased\":true,\"erasureEventId\":\"11111111-2222-3333-4444-555555555555\"}";

        assertThat(derivation.summarize("FILE_CHANGED", payload)).contains("erased");
    }

    @ParameterizedTest
    @MethodSource("knownEventSummaries")
    void summarizesKnownEventTypes(String type, String payload, String expected) {
        assertThat(derivation.summarize(type, payload)).isEqualTo(expected);
    }

    static Stream<org.junit.jupiter.params.provider.Arguments> knownEventSummaries() {
        return Stream.of(
                arguments("FILE_SNAPSHOT", "{\"path\":\"src/Main.java\"}", "File snapshot src/Main.java"),
                arguments("PTY_COMMAND", "{\"command\":\"javac Main.java\"}", "Command javac Main.java"),
                arguments("PTY_OUTPUT", "{\"truncated\":false}", "Command output"),
                arguments("PTY_OUTPUT", "{\"truncated\":true}", "Command output (truncated)"),
                arguments("RUN_STARTED", "{\"kind\":\"tests\"}", "Run started tests"),
                arguments("RUN_FINISHED", "{\"kind\":\"tests\",\"exitCode\":1,\"durationMs\":25}",
                        "Run finished tests (exit 1, 25ms)"),
                arguments("GIT_PUSH_REJECTED", "{\"ref\":\"main\",\"reasonCode\":\"POLICY\"}",
                        "Push rejected main (POLICY)"),
                arguments("ATTEMPT_FROZEN", "{\"mode\":\"deadline\"}", "Attempt frozen (deadline)"),
                arguments("SESSION_STARTED", "{}", "Session started"),
                arguments("SESSION_ENDED", "{\"reason\":\"submitted\"}", "Session ended (submitted)"),
                arguments("SESSION_SUPERSEDED", "{\"deviceChanged\":true}",
                        "Session superseded (deviceChanged=true)"),
                arguments("SESSION_REVOKED", "{\"reason\":\"logout\"}", "Session revoked (logout)"),
                arguments("HEARTBEAT", "{\"intervalSec\":20}", "Heartbeat (20s)"),
                arguments("BUFFER_RESUMED", "{\"bufferedCount\":3}", "Connection resumed (3 buffered)"),
                arguments("EGRESS_BLOCKED", "{\"destinationHost\":\"example.test\",\"count\":2}",
                        "Egress blocked to example.test x2"),
                arguments("EDITOR_INSERTION", "{\"path\":\"src/A.java\",\"insertedChars\":900}",
                        "Large insertion in src/A.java (900 chars, no keyboard paste)"),
                arguments("PREVIEW_WINDOW_OPENED", "{\"port\":4200}", "Preview window opened (port 4200)"),
                arguments("PREVIEW_WINDOW_CLOSED", "{\"durationMs\":61000}", "Preview window closed (61000ms open)"),
                arguments("DEVTOOLS_OPENED", "{}", "Developer tools opened"),
                arguments("DEVTOOLS_CLOSED", "{\"durationMs\":9000}", "Developer tools closed (9000ms open)"),
                arguments("DEVTOOLS_CONSOLE_COMMAND", "{\"expression\":\"window.answer * 2\"}",
                        "DevTools console: window.answer * 2"),
                arguments("DEVTOOLS_CONSOLE_COMMAND", "{\"expression\":\"a\\nb\",\"resultType\":\"undefined\"}",
                        "DevTools console: a b"),
                arguments("BROWSER_CONSOLE_SUMMARY",
                        "{\"errorCount\":3,\"warningCount\":1,\"errors\":[{\"message\":\"TypeError\"}]}",
                        "Preview console: 3 errors, 1 warnings"),
                arguments("BROWSER_CONSOLE_LOG",
                        "{\"entries\":[{\"level\":\"error\",\"message\":\"boom\",\"count\":2},"
                                + "{\"level\":\"log\",\"message\":\"hi\",\"count\":1}],\"dropped\":3}",
                        "Preview console log: 6 messages (2 errors)"),
                arguments("BROWSER_CONSOLE_LOG",
                        "{\"entries\":[{\"level\":\"error\",\"message\":\"a\",\"count\":2147483647},"
                                + "{\"level\":\"error\",\"message\":\"b\",\"count\":1}]}",
                        "Preview console log: 2147483648 messages (2147483648 errors)"),
                arguments("BROWSER_CONSOLE_LOG",
                        "{\"entries\":[{\"level\":\"error\",\"message\":\"a\",\"count\":2147483648}]}",
                        "Preview console log: 2147483648 messages (2147483648 errors)"),
                arguments("BROWSER_CONSOLE_LOG",
                        "{\"entries\":[{\"level\":\"info\",\"message\":\"a\",\"count\":2147483647}],"
                                + "\"dropped\":2147483647}",
                        "Preview console log: 4294967294 messages (0 errors)"),
                arguments("APP_QUIT", "{\"during\":\"ATTEMPT\"}", "App quit (ATTEMPT)"),
                arguments("AI_REQUEST", "{\"interactionKey\":\"k-2\"}", "AI request k-2"),
                arguments("AI_RESPONSE", "{\"interactionKey\":\"k-2\",\"state\":\"completed\"}",
                        "AI response k-2 (completed)"),
                arguments("CHAIN_VERDICT", "{\"status\":\"VALID\"}", "CHAIN_VERDICT VALID"),
                arguments("GAP_VERDICT", "{\"verdict\":\"PARTIAL\"}", "GAP_VERDICT PARTIAL"),
                arguments("BATCH_REJECTED", "{}", "BATCH_REJECTED "),
                arguments("ENV_REPORTED", "{\"appVersion\":\"1.2\",\"os\":\"Linux\"}",
                        "Environment 1.2 on Linux"),
                arguments("ANCHOR_PUBLISHED", "{\"day\":\"2026-10-10\"}", "Anchor published for 2026-10-10"),
                arguments("FILE_CHANGED", null, "FILE_CHANGED"),
                arguments("FILE_CHANGED", "not-json", "FILE_CHANGED"));
    }

    @Test
    void readsTheErasureEventIdOnlyFromAnErasedPayload() {
        UUID eventId = UUID.fromString("11111111-2222-3333-4444-555555555555");

        assertThat(derivation.erasureEventId(
                "{\"erased\":true,\"erasureEventId\":\"11111111-2222-3333-4444-555555555555\"}"))
                .isEqualTo(eventId);
        assertThat(derivation.erasureEventId("{\"erased\":false,\"erasureEventId\":\"11111111-2222-3333-4444-555555555555\"}"))
                .isNull();
        assertThat(derivation.erasureEventId("{\"erased\":true,\"erasureEventId\":\" \"}")).isNull();
        assertThat(derivation.erasureEventId("not-json")).isNull();
    }
}
