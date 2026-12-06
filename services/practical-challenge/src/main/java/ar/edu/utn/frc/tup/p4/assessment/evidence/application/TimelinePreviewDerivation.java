package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePreview;

import java.util.Set;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/**
 * Derives the bounded preview of a timeline item from its type and payload (CON-111).
 * It reads the payload the page already fetched, so it adds no read per row, and exposes only an
 * identity and counts: a diff, a pasted text, a terminal chunk or an AI message stay in the lazy
 * payload endpoint. An unknown, erased or unreadable payload yields no preview (CON-900).
 *
 * <p>{@code applied} is only the paste the agent applied to the document: whether the policy allowed a tool call
 * is not shown in the list, since an allowed {@code list_dir} applies nothing.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class TimelinePreviewDerivation {

    /** Cap of the subject, so one pathological path cannot dominate a page. */
    private static final int SUBJECT_LIMIT = 160;

    /** The AI events that belong to an agent turn and say which one. */
    private static final Set<String> AI_TURN_TYPES =
            Set.of("AI_REQUEST", "AI_RESPONSE", "AI_TOOL_CALL", "AI_TURN_FINISHED");

    /**
     * The events an agent tool call leaves besides the call itself: its proposal, its resolution, its application
     * or revert and the terminal command it launched. They name the turn and the call, so the list can show them as
     * one action of the agent.
     */
    private static final Set<String> TOOL_CALL_TYPES = Set.of("AI_TOOL_CALL", "AGENT_EDIT_PROPOSED",
            "AGENT_EDIT_RESOLVED", "AGENT_EDIT_APPLIED", "AGENT_EDIT_REVERTED", "PTY_COMMAND");

    /** JSON codec of the stored payload. */
    private final JsonMapper json;

    /**
     * Creates the derivation.
     * @param jsonMapper the shared JSON mapper
     */
    public TimelinePreviewDerivation(JsonMapper jsonMapper) {
        this.json = jsonMapper;
    }

    /**
     * Builds the preview of one item.
     * @param type the event type
     * @param payloadJson the raw payload JSON, or null
     * @return the preview, never null
     */
    public TimelinePreview preview(String type, String payloadJson) {
        JsonNode payload = read(payloadJson);
        if (payload == null || payload.path("erased").asBoolean(false)) {
            return TimelinePreview.NONE;
        }
        TimelinePreview preview = byType(type, payload);
        String turn = blankToNull(text(payload, "turnId"));
        if (AI_TURN_TYPES.contains(type)) {
            preview = preview.withTurn(turn, payload.path("continuation").asBoolean(false));
        } else if (turn != null && TOOL_CALL_TYPES.contains(type)) {
            preview = preview.withTurn(turn, null);
        }
        if (!TOOL_CALL_TYPES.contains(type)) {
            return preview;
        }
        String kind = "AI_TOOL_CALL".equals(type) ? blankToNull(AiEventReading.toolKind(payload)) : null;
        return preview.withToolCall(blankToNull(text(payload, "toolCallId")), kind);
    }

    // A command has no file: the command is what the row is about.
    private String toolSubject(JsonNode payload) {
        boolean command = AiEvidenceTypes.KIND_COMMAND.equals(AiEventReading.toolKind(payload));
        return subject(payload, command ? "command" : "path");
    }

    private TimelinePreview byType(String type, JsonNode payload) {
        return switch (type) {
            case "FILE_CHANGED" -> new TimelinePreview(subject(payload, "path"), blankToNull(text(payload, "op")),
                    integer(payload, "linesAdded"), integer(payload, "linesRemoved"), null, null, null, null, null,
                    null, null, null, null);
            case "FILE_SNAPSHOT" -> named(subject(payload, "path"), null);
            case "EDITOR_COPY" -> new TimelinePreview(subject(payload, "file"), null, null, null,
                    integer(payload, "lines"), integer(payload, "characters"), null, null, null, null, null, null,
                    null);
            case "EDITOR_PASTE" -> new TimelinePreview(subject(payload, "file"), null, null, null, null, null,
                    integer(payload, "recordedBytes"), bool(payload, "applied"), null, null, null, null, null);
            case "EDITOR_INSERTION" -> new TimelinePreview(subject(payload, "path"), null, null, null,
                    integer(payload, "insertedLines"), integer(payload, "insertedChars"), null, null, null, null, null,
                    null, null);
            case "PTY_COMMAND" -> launched(named(subject(payload, "command"), null), payload);
            case "RUN_STARTED", "RUN_FINISHED" ->
                    launched(named(subject(payload, "command"), blankToNull(text(payload, "kind"))), payload);
            case "AI_TOOL_CALL" -> new TimelinePreview(toolSubject(payload),
                    blankToNull(text(payload, "toolName")), integer(payload, "linesAdded"),
                    integer(payload, "linesRemoved"), null, null, null, null, null, null, null, null, null);
            case "AGENT_EDIT_APPLIED" -> named(subject(payload, "path"), "AGENT_APPLIED");
            case "AGENT_EDIT_REVERTED" -> new TimelinePreview(subject(payload, "path"),
                    blankToNull(text(payload, "via")), null, integer(payload, "linesRemoved"), null, null, null,
                    null, null, null, null, null, null);
            case "AGENT_EDIT_PROPOSED" -> new TimelinePreview(subject(payload, "path"),
                    blankToNull(text(payload, "toolName")), integer(payload, "linesAdded"),
                    integer(payload, "linesRemoved"), null, null, null, null, null, null, null, null, null);
            case "AGENT_EDIT_RESOLVED" -> new TimelinePreview(subject(payload, "path"),
                    blankToNull(text(payload, "resolution")), integer(payload, "linesKept"), null, null, null, null,
                    null, null, null, null, null, null);
            case "AI_POLICY_DENIED" -> named(subject(payload, "toolName"), blankToNull(text(payload, "reason")));
            case "IDE_AI_SETTINGS_CHANGED" ->
                    named(subject(payload, "settingKey"), blankToNull(text(payload, "scope")));
            case "GIT_PUSH_ACCEPTED" -> new TimelinePreview(subject(payload, "ref"),
                    blankToNull(text(payload, "clientTrigger")),
                    integer(payload, "addedLines"), integer(payload, "removedLines"), null, null, null, null, null,
                    null, null, null, null);
            case "GIT_PUSH_REJECTED" -> named(subject(payload, "ref"), blankToNull(text(payload, "reasonCode")));
            case "ENV_REPORTED" -> named(subject(payload, "os"), blankToNull(text(payload, "appVersion")));
            case "DEVTOOLS_CONSOLE_COMMAND" -> named(subject(payload, "expression"), devtoolsDetail(payload));
            default -> TimelinePreview.NONE;
        };
    }

    // The preview of a fact that only has a subject and a qualifying code.
    private static TimelinePreview named(String subject, String detail) {
        return new TimelinePreview(subject, detail, null, null, null, null, null, null, null, null, null, null,
                null);
    }

    // Who launched a command or a run, when the client says so.
    private TimelinePreview launched(TimelinePreview preview, JsonNode payload) {
        return new TimelinePreview(preview.subject(), preview.detail(), null, null, null, null, null, null,
                blankToNull(text(payload, "launchedBy")), null, null, null, null);
    }

    // An exception is the outcome worth telling apart from a result type.
    private String devtoolsDetail(JsonNode payload) {
        if (payload.path("exception").asBoolean(false)) {
            return "exception";
        }
        return blankToNull(text(payload, "resultType"));
    }

    private String subject(JsonNode payload, String field) {
        String value = text(payload, field).strip();
        if (value.isEmpty()) {
            return null;
        }
        return value.length() <= SUBJECT_LIMIT ? value : value.substring(0, SUBJECT_LIMIT);
    }

    private String text(JsonNode payload, String field) {
        return payload.path(field).asString("");
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private Integer integer(JsonNode payload, String field) {
        JsonNode node = payload.path(field);
        return node.isNumber() ? node.asInt() : null;
    }

    private Boolean bool(JsonNode payload, String field) {
        JsonNode node = payload.path(field);
        return node.isBoolean() ? node.asBoolean() : null;
    }

    private JsonNode read(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            return null;
        }
        try {
            return json.readTree(payloadJson);
        } catch (RuntimeException unreadable) {
            return null;
        }
    }
}
