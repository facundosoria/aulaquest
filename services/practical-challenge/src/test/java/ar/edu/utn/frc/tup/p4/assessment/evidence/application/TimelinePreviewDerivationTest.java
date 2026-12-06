package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePreview;

import tools.jackson.databind.json.JsonMapper;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The bounded identity of a fact: what the list shows about it, and what it must never show
 * (the stored content, which belongs to the authorized payload read).
 */
class TimelinePreviewDerivationTest {

    private final TimelinePreviewDerivation derivation =
            new TimelinePreviewDerivation(JsonMapper.builder().build());

    @Test
    void identifiesAFileChange() {
        TimelinePreview preview = derivation.preview("FILE_CHANGED",
                "{\"path\":\"src/A.java\",\"op\":\"MODIFY\",\"linesAdded\":3,\"linesRemoved\":1}");

        assertThat(preview.subject()).isEqualTo("src/A.java");
        assertThat(preview.detail()).isEqualTo("MODIFY");
        assertThat(preview.addedLines()).isEqualTo(3);
        assertThat(preview.removedLines()).isEqualTo(1);
    }

    @Test
    void identifiesAClipboardCopyWithoutAnyText() {
        TimelinePreview preview = derivation.preview("EDITOR_COPY",
                "{\"file\":\"src/A.java\",\"lines\":12,\"characters\":340,\"textHash\":\"sha256:abc\"}");

        assertThat(preview.subject()).isEqualTo("src/A.java");
        assertThat(preview.lines()).isEqualTo(12);
        assertThat(preview.characters()).isEqualTo(340);
    }

    @Test
    void identifiesAClipboardPasteWithoutItsContent() {
        TimelinePreview preview = derivation.preview("EDITOR_PASTE",
                "{\"file\":\"src/A.java\",\"applied\":true,\"recordedBytes\":420,\"content\":\"SECRET\"}");

        assertThat(preview.subject()).isEqualTo("src/A.java");
        assertThat(preview.bytes()).isEqualTo(420);
        assertThat(preview.applied()).isTrue();
        assertThat(preview.toString()).doesNotContain("SECRET");
    }

    @Test
    void identifiesALargeInsertionBySizeOnly() {
        TimelinePreview preview = derivation.preview("EDITOR_INSERTION",
                "{\"path\":\"src/A.java\",\"insertedChars\":900,\"insertedLines\":30,\"textHash\":\"h\","
                        + "\"reason\":\"NO_KEYBOARD_PASTE\"}");

        assertThat(preview.subject()).isEqualTo("src/A.java");
        assertThat(preview.lines()).isEqualTo(30);
        assertThat(preview.characters()).isEqualTo(900);
    }

    @Test
    void identifiesACommandAndAPush() {
        assertThat(derivation.preview("PTY_COMMAND", "{\"command\":\"./mvnw test\"}").subject())
                .isEqualTo("./mvnw test");
        assertThat(derivation.preview("GIT_PUSH_ACCEPTED", "{\"ref\":\"main\",\"addedLines\":10}").subject())
                .isEqualTo("main");
    }

    @Test
    void toolCallKindComesFromV1ToolName() {
        // Written before the kind existed: only the tool name says it is a command.
        assertThat(derivation.preview("AI_TOOL_CALL",
                "{\"toolName\":\"run_in_terminal\",\"command\":\"tpi-run test\",\"path\":null}").subject())
                .isEqualTo("tpi-run test");
        assertThat(derivation.preview("AI_TOOL_CALL", "{\"toolName\":\"read_file\",\"path\":\"src/A.java\"}")
                .subject()).isEqualTo("src/A.java");
        assertThat(derivation.preview("AI_TOOL_CALL",
                "{\"toolName\":\"run_in_terminal\",\"kind\":\"COMMAND\",\"command\":\"tpi-run x\"}").subject())
                .isEqualTo("tpi-run x");
    }

    @Test
    void anAllowedToolCallIsNeverShownAsApplied() {
        TimelinePreview listing = derivation.preview("AI_TOOL_CALL",
                "{\"toolName\":\"list_dir\",\"kind\":\"LIST\",\"path\":\".\",\"allowed\":true,"
                        + "\"turnId\":\"t-1\",\"toolCallId\":\"call-1\"}");

        assertThat(listing.applied()).isNull();
        assertThat(listing.toolKind()).isEqualTo("LIST");
        assertThat(listing.toolCallId()).isEqualTo("call-1");
        assertThat(listing.turnId()).isEqualTo("t-1");
    }

    @Test
    void theKindOfAnOlderToolCallComesFromItsName() {
        assertThat(derivation.preview("AI_TOOL_CALL", "{\"toolName\":\"read_file\",\"path\":\"src/A.java\"}")
                .toolKind()).isEqualTo("READ");
    }

    @Test
    void theEventsOfOneAgentEditNameTheirToolCallAndTurn() {
        for (String type : new String[] {"AGENT_EDIT_PROPOSED", "AGENT_EDIT_RESOLVED", "AGENT_EDIT_APPLIED",
                "AGENT_EDIT_REVERTED"}) {
            TimelinePreview preview = derivation.preview(type,
                    "{\"path\":\"src/A.java\",\"turnId\":\"t-1\",\"toolCallId\":\"call-1\"}");

            assertThat(preview.toolCallId()).as(type).isEqualTo("call-1");
            assertThat(preview.turnId()).as(type).isEqualTo("t-1");
            assertThat(preview.toolKind()).as(type).isNull();
            assertThat(preview.continuation()).as(type).isNull();
        }
    }

    @Test
    void anAgentCommandNamesItsToolCallAndAStudentCommandDoesNot() {
        TimelinePreview agent = derivation.preview("PTY_COMMAND",
                "{\"command\":\"tpi-run test\",\"launchedBy\":\"AGENT\",\"turnId\":\"t-1\","
                        + "\"toolCallId\":\"call-2\"}");
        TimelinePreview student = derivation.preview("PTY_COMMAND", "{\"command\":\"ls\"}");

        assertThat(agent.toolCallId()).isEqualTo("call-2");
        assertThat(agent.turnId()).isEqualTo("t-1");
        assertThat(student.toolCallId()).isNull();
        assertThat(student.turnId()).isNull();
    }

    @Test
    void aFileChangeNamesNoToolCall() {
        TimelinePreview preview = derivation.preview("FILE_CHANGED",
                "{\"path\":\"src/A.java\",\"op\":\"MODIFY\",\"toolCallId\":\"call-1\",\"turnId\":\"t-1\"}");

        assertThat(preview.toolCallId()).isNull();
        assertThat(preview.turnId()).isNull();
    }

    @Test
    void carriesTheLauncherOfACommand() {
        assertThat(derivation.preview("PTY_COMMAND", "{\"command\":\"ls\",\"launchedBy\":\"AGENT\"}")
                .launchedBy()).isEqualTo("AGENT");
        assertThat(derivation.preview("PTY_COMMAND", "{\"command\":\"ls\"}").launchedBy()).isNull();
    }

    @Test
    void carriesThePushTriggerSoTheViewCanTellAutomaticPushesApart() {
        assertThat(derivation.preview("GIT_PUSH_ACCEPTED",
                "{\"ref\":\"main\",\"clientTrigger\":\"AUTO_PERIODIC\"}").detail())
                .isEqualTo("AUTO_PERIODIC");
        assertThat(derivation.preview("GIT_PUSH_ACCEPTED", "{\"ref\":\"main\",\"clientTrigger\":\" \"}").detail())
                .isNull();
        assertThat(derivation.preview("GIT_PUSH_ACCEPTED", "{\"ref\":\"main\"}").detail()).isNull();
    }

    @Test
    void capsALongSubject() {
        String command = "x".repeat(400);

        assertThat(derivation.preview("PTY_COMMAND", "{\"command\":\"" + command + "\"}").subject())
                .hasSize(160);
    }

    @Test
    void neverLeaksTheAiMessageText() {
        TimelinePreview preview = derivation.preview("AI_REQUEST",
                "{\"interactionKey\":\"k-1\",\"message\":\"SECRET\"}");

        assertThat(preview.isEmpty()).isTrue();
    }

    @Test
    void yieldsTheEmptyPreviewForAnErasedPayload() {
        TimelinePreview preview = derivation.preview("FILE_CHANGED",
                "{\"erased\":true,\"erasureEventId\":\"11111111-2222-3333-4444-555555555555\"}");

        assertThat(preview.isEmpty()).isTrue();
    }

    @Test
    void identifiesADevtoolsConsoleCommandByItsExpressionAndResult() {
        TimelinePreview number = derivation.preview("DEVTOOLS_CONSOLE_COMMAND",
                "{\"expression\":\"window.answer * 2\",\"resultType\":\"number\",\"resultPreview\":\"42\"}");
        TimelinePreview failed = derivation.preview("DEVTOOLS_CONSOLE_COMMAND",
                "{\"expression\":\"boom()\",\"resultType\":\"object\",\"exception\":true}");
        TimelinePreview withoutResult = derivation.preview("DEVTOOLS_CONSOLE_COMMAND",
                "{\"expression\":\"while (true) {}\"}");

        assertThat(number.subject()).isEqualTo("window.answer * 2");
        assertThat(number.detail()).isEqualTo("number");
        assertThat(number.addedLines()).isNull();
        assertThat(failed.detail()).isEqualTo("exception");
        assertThat(withoutResult.subject()).isEqualTo("while (true) {}");
        assertThat(withoutResult.detail()).isNull();
    }

    @Test
    void capsALongDevtoolsExpressionAsTheSubject() {
        String expression = "x".repeat(400);

        assertThat(derivation.preview("DEVTOOLS_CONSOLE_COMMAND", "{\"expression\":\"" + expression + "\"}")
                .subject()).hasSize(160);
    }

    @Test
    void neverThrowsForAnUnknownTypeOrAnUnreadablePayload() {
        assertThat(derivation.preview("SOME_FUTURE_TYPE", "{\"path\":\"x\"}").isEmpty()).isTrue();
        assertThat(derivation.preview("FILE_CHANGED", "not json").isEmpty()).isTrue();
        assertThat(derivation.preview("FILE_CHANGED", null).isEmpty()).isTrue();
    }
}
