package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.contract.AiEvidenceTypes;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Derives the one-line summary of a timeline item from its type and payload
 * (CON-100 to CON-111). It never returns the payload itself, and never the text of
 * an AI message: that content is the payload endpoint's job.
 */
@Component
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public class TimelineSummaryDerivation {

    /** JSON codec of the stored payload. */
    private final JsonMapper json;

    /**
     * Creates the derivation.
     * @param jsonMapper the shared JSON mapper
     */
    public TimelineSummaryDerivation(JsonMapper jsonMapper) {
        this.json = jsonMapper;
    }

    /**
     * Builds the summary of an item.
     * @param type the event type
     * @param payloadJson the raw payload JSON, or null
     * @return the summary line
     */
    public String summarize(String type, String payloadJson) {
        JsonNode payload = read(payloadJson);
        if (payload == null) {
            return type;
        }
        if (payload.path("erased").asBoolean(false)) {
            return type + " (payload erased)";
        }
        return switch (type) {
            case "FILE_CHANGED" -> fileChanged(payload);
            case "FILE_SNAPSHOT" -> "File snapshot " + text(payload, "path");
            case "PTY_COMMAND" -> "Command " + text(payload, "command") + launcher(payload);
            case "PTY_OUTPUT" -> "Command output" + (payload.path("truncated").asBoolean(false) ? " (truncated)" : "");
            case "RUN_STARTED" -> "Run started " + text(payload, "kind") + launcher(payload);
            case "RUN_FINISHED" -> runFinished(payload);
            case "GIT_PUSH_ACCEPTED" -> "Push " + text(payload, "ref") + " (" + payload.path("commitCount").asInt()
                    + " commits, +" + payload.path("addedLines").asInt() + "/-" + payload.path("removedLines").asInt() + ")";
            case "GIT_PUSH_REJECTED" -> "Push rejected " + text(payload, "ref") + " (" + text(payload, "reasonCode") + ")";
            case "ATTEMPT_FROZEN" -> "Attempt frozen (" + text(payload, "mode") + ")";
            case "SESSION_STARTED" -> "Session started";
            case "SESSION_ENDED" -> "Session ended (" + text(payload, "reason") + ")";
            case "SESSION_SUPERSEDED" -> "Session superseded (deviceChanged=" + payload.path("deviceChanged").asBoolean(false) + ")";
            case "SESSION_REVOKED" -> "Session revoked (" + text(payload, "reason") + ")";
            case "HEARTBEAT" -> "Heartbeat (" + payload.path("intervalSec").asInt() + "s)";
            case "BUFFER_RESUMED" -> "Connection resumed (" + payload.path("bufferedCount").asInt() + " buffered)";
            case "EGRESS_BLOCKED" -> "Egress blocked to " + text(payload, "destinationHost") + " x" + payload.path("count").asInt();
            case "EDITOR_INSERTION" -> "Large insertion in " + text(payload, "path") + " ("
                    + payload.path("insertedChars").asInt() + " chars, no keyboard paste)";
            case "PREVIEW_WINDOW_OPENED" -> "Preview window opened (port " + payload.path("port").asInt() + ")";
            case "PREVIEW_WINDOW_CLOSED" -> "Preview window closed" + openFor(payload);
            case "DEVTOOLS_OPENED" -> "Developer tools opened";
            case "DEVTOOLS_CLOSED" -> "Developer tools closed" + openFor(payload);
            case "BROWSER_CONSOLE_SUMMARY" -> "Preview console: " + payload.path("errorCount").asInt()
                    + " errors, " + payload.path("warningCount").asInt() + " warnings";
            case "BROWSER_CONSOLE_LOG" -> consoleLog(payload);
            case "DEVTOOLS_CONSOLE_COMMAND" -> "DevTools console: " + oneLine(text(payload, "expression"));
            case "APP_QUIT" -> "App quit (" + text(payload, "during") + ")";
            case "AI_REQUEST" -> "AI request " + text(payload, "interactionKey");
            case "AI_RESPONSE" -> "AI response " + text(payload, "interactionKey") + " (" + text(payload, "state") + ")";
            case "AI_POLICY_DENIED" -> "AI policy denied (" + text(payload, "reason") + ")" + toolOf(payload);
            case "IDE_AI_SETTINGS_CHANGED" -> "IDE AI setting changed " + text(payload, "settingKey");
            case "AI_TOOL_CALL" -> "AI tool call " + text(payload, "toolName") + " " + toolTarget(payload)
                    + (payload.path("allowed").asBoolean(true) ? "" : " (discarded)");
            case "AI_TURN_FINISHED" -> "AI turn finished (" + text(payload, "reason") + ", "
                    + payload.path("steps").asInt() + " steps)";
            case "AGENT_EDIT_APPLIED" -> "Agent edit applied to " + text(payload, "path");
            case "AGENT_EDIT_REVERTED" -> "Agent edit reverted in " + text(payload, "path") + " ("
                    + text(payload, "via") + ")";
            case "AGENT_EDIT_PROPOSED" -> "Agent edit proposed for " + text(payload, "path");
            case "AGENT_EDIT_RESOLVED" -> "Agent edit " + text(payload, "resolution").toLowerCase(java.util.Locale.ROOT)
                    + " in " + text(payload, "path");
            case "AI_REJECTED" -> "AI rejected (" + text(payload, "reasonCode") + ")";
            case "ENV_REPORTED" -> "Environment " + text(payload, "appVersion") + " on " + text(payload, "os");
            case "ANCHOR_PUBLISHED" -> "Anchor published for " + text(payload, "day");
            case "CHAIN_VERDICT", "GAP_VERDICT", "BATCH_REJECTED" -> verdict(type, payload);
            default -> type;   // CON-900: an unknown type must not break the page.
        };
    }

    /**
     * Summary of a console log batch, counting each repetition and what the client dropped.
     *
     * @param payload payload of a BROWSER_CONSOLE_LOG
     * @return a text like "Preview console log: 4 messages (2 errors)"
     */
    private String consoleLog(JsonNode payload) {
        long messages = 0;
        long errors = 0;
        for (JsonNode entry : payload.path("entries")) {
            long count = Math.max(1L, entry.path("count").asLong(1L));
            messages += count;
            errors += "error".equals(entry.path("level").asString("")) ? count : 0;
        }
        messages += Math.max(0L, payload.path("dropped").asLong(0L));
        return "Preview console log: " + messages + " messages (" + errors + " errors)";
    }

    private String toolTarget(JsonNode payload) {
        return AiEvidenceTypes.KIND_COMMAND.equals(AiEventReading.toolKind(payload)) ? text(payload, "command")
                : text(payload, "path");
    }

    // The summary is one line: an expression typed in the console may span several.
    private String oneLine(String value) {
        return value.replace('\n', ' ').replace('\r', ' ');
    }

    private String toolOf(JsonNode payload) {
        String tool = text(payload, "toolName");
        return tool.isEmpty() ? "" : " " + tool;
    }

    private String launcher(JsonNode payload) {
        String by = text(payload, "launchedBy");
        return by.isEmpty() ? "" : " by " + by.toLowerCase(java.util.Locale.ROOT);
    }

    private String fileChanged(JsonNode payload) {
        return text(payload, "op") + " " + text(payload, "path") + " (+" + payload.path("linesAdded").asInt()
                + "/-" + payload.path("linesRemoved").asInt() + ")";
    }

    private String runFinished(JsonNode payload) {
        return "Run finished " + text(payload, "kind") + " (exit " + payload.path("exitCode").asInt()
                + ", " + payload.path("durationMs").asLong() + "ms)";
    }

    private String openFor(JsonNode payload) {
        return " (" + payload.path("durationMs").asLong() + "ms open)";
    }

    private String verdict(String type, JsonNode payload) {
        return type + " " + payload.path("status").asString(payload.path("verdict").asString(""));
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

    private String text(JsonNode payload, String field) {
        return payload.path(field).asString("");
    }

    /**
     * Reads the erasure event id of an erased payload, for the payload endpoint.
     * @param payloadJson the raw payload JSON
     * @return the erasure event id, or null
     */
    public UUID erasureEventId(String payloadJson) {
        JsonNode payload = read(payloadJson);
        if (payload == null || !payload.path("erased").asBoolean(false)) {
            return null;
        }
        String id = payload.path("erasureEventId").asString("");
        return id.isBlank() ? null : UUID.fromString(id);
    }
}
