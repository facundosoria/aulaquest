package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/**
 * Client event catalog of CON-100 to CON-110 and ING-011: the types a client may submit,
 * the sources allowed for each one, and the minimum payload fields. Server-only types
 * are deliberately absent, so a client claiming one is rejected as unknown.
 *
 * <p>CAPTURE_INTERRUPTED, CAPTURE_RESUMED, BUFFER_RESUMED, EDITOR_COPY and EDITOR_PASTE
 * are emitted by the desktop agent and declared by its shared contract package, but the
 * wiki catalog has not listed them yet; they stay accepted here until the catalog catches
 * up. FILE_CHANGED does not require {@code diff}: a generated file such as a lockfile leaves it out
 * and says {@code diffOmitted: "GENERATED"}.
 *
 * <p>EDITOR_INSERTION is the desktop agent's note that a large block of text entered an editor with
 * no keyboard paste to explain it. It carries the size and the hash of the text, never the text, and
 * the desktop emits it only for a session whose accepted consent is version 4 or later.
 *
 * <p>The preview window events (PREVIEW_WINDOW_OPENED, PREVIEW_WINDOW_CLOSED, DEVTOOLS_OPENED,
 * DEVTOOLS_CLOSED and BROWSER_CONSOLE_SUMMARY) are emitted by the desktop main process for the
 * stacks that serve a web front, and APP_QUIT is the desktop's own shutdown marker. All of them
 * are sourced APP. A preview attempt to leave the allowed origin is an EGRESS_BLOCKED whose
 * origin is PREVIEW and whose source is APP; the origin and the source must agree. BROWSER_CONSOLE_LOG
 * carries the messages the page of the preview wrote to its console, in a bounded batch, and the
 * desktop emits it only for a session whose accepted consent is version 5 or later. A RUN of a
 * long-lived dev server may carry the optional serverPort it serves, which needs no rule.
 * DEVTOOLS_CONSOLE_COMMAND records one expression the student ran in the console of the preview's
 * developer tools and the bounded preview of its result, and the desktop emits it only for a session
 * whose accepted consent is version 7 or later. See assessment-preview-events-contract.
 */
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidDuplicateLiterals", "PMD.CognitiveComplexity"})
public final class AssessmentClientEventCatalog {

    /** Payload field with the relative path of a file. */
    private static final String PATH = "path";

    /** Payload field with the hash of a copied, pasted or inserted text. */
    private static final String TEXT_HASH = "textHash";

    /** Type of the blocked-connection event, whose origin and source must agree. */
    private static final String EGRESS_BLOCKED = "EGRESS_BLOCKED";

    /** Type of the console summary of the preview window. */
    private static final String BROWSER_CONSOLE_SUMMARY = "BROWSER_CONSOLE_SUMMARY";

    /** Payload field that says who attempted the blocked connection. */
    private static final String ORIGIN_FIELD = "origin";

    /** Origin of a connection the preview window refused. */
    private static final String PREVIEW_ORIGIN = "PREVIEW";

    /** Type of the batch of messages the page of the preview wrote to its console. */
    private static final String BROWSER_CONSOLE_LOG = "BROWSER_CONSOLE_LOG";

    /** Type of a command the student typed in the console of the preview's developer tools. */
    private static final String DEVTOOLS_CONSOLE_COMMAND = "DEVTOOLS_CONSOLE_COMMAND";

    /** Payload field of a developer tools command with the expression the student ran. */
    private static final String EXPRESSION_FIELD = "expression";

    /** Longest expression of a developer tools command, already cut and redacted by the client. */
    private static final int MAX_EXPRESSION_CHARS = 2000;

    /** Longest preview of the result of a developer tools command, already cut by the client. */
    private static final int MAX_RESULT_PREVIEW_CHARS = 300;

    /** Result types a developer tools command may name. */
    private static final Set<String> RESULT_TYPES = Set.of("string", "number", "boolean", "undefined", "object",
            "function", "symbol", "bigint");

    /** Consent version from which the console of the preview's developer tools may be recorded. */
    private static final int DEVTOOLS_CONSENT_VERSION = 7;

    /** Payload field of a console log batch with its messages. */
    private static final String ENTRIES_FIELD = "entries";

    /** Most messages one console log batch may carry; the rest are only counted in {@code dropped}. */
    private static final int MAX_LOG_ENTRIES = 20;

    /** Longest message of a console log entry, already cut to its first line by the client. */
    private static final int MAX_LOG_MESSAGE_CHARS = 300;

    /** Largest number of repetitions of one entry, and of dropped messages, a batch may state. */
    private static final long MAX_LOG_COUNT = 1_000_000L;

    /** Largest line number of a console log entry. */
    private static final long MAX_LOG_LINE = 10_000_000L;

    /** Characters that end a line: a message must be a single line, whichever of them a client would use. */
    private static final Pattern LINE_BREAK = Pattern.compile("[\\n\\r\\u0085\\u2028\\u2029]");

    /** Longest script path of a console log entry. */
    private static final int MAX_LOG_PATH_CHARS = 512;

    /** Levels a console log entry may have. */
    private static final Set<String> LOG_LEVELS = Set.of("log", "info", "warn", "error", "debug");

    /** Optional payload field of the console summary that describes the most frequent errors. */
    private static final String ERRORS_FIELD = "errors";

    /** Moment an app-sourced event was observed; shared by the focus and preview events. */
    private static final String OBSERVED_AT = "observedAt";

    /** Opaque id of the preview window an event belongs to. */
    private static final String WINDOW_ID = "windowId";

    /** Type of the large insertion that no keyboard paste explains. */
    private static final String EDITOR_INSERTION = "EDITOR_INSERTION";

    /** The only reason an insertion event carries today. */
    private static final String NO_KEYBOARD_PASTE = "NO_KEYBOARD_PASTE";

    /** Longest relative path an insertion may name. */
    private static final int MAX_INSERTION_PATH_CHARS = 1024;

    /** Payload fields that would carry the inserted text itself, which the event must never hold. */
    private static final List<String> INSERTION_TEXT_FIELDS = List.of("content", "text", "insertedText");

    /** Most console errors a summary may describe; the rest are only counted. */
    private static final int MAX_CONSOLE_ERRORS = 5;

    /** Type of the run start, which gains the optional launcher in consent version 6. */
    private static final String RUN_STARTED = "RUN_STARTED";

    /** Optional payload field of a run start that says who launched it. */
    private static final String LAUNCHED_BY = "launchedBy";

    /** Launchers a run start may name. */
    private static final Set<String> LAUNCHERS = Set.of("STUDENT", "AGENT");

    /** How an agent edit was reverted. */
    private static final Set<String> REVERT_VIAS = Set.of("undo", "manual");

    /** Payload field with the identity of a tool call. */
    private static final String TOOL_CALL_ID = "toolCallId";

    /** How the student resolved a proposed agent edit. */
    private static final Set<String> RESOLUTIONS = Set.of("ACCEPTED", "REJECTED", "MODIFIED");

    /** Type of a command typed in the student's terminal or launched by the agent. */
    private static final String PTY_COMMAND = "PTY_COMMAND";

    /** Type of a change to a file of the workspace. */
    private static final String FILE_CHANGED = "FILE_CHANGED";

    /** Optional payload field of a command with the turn that launched it. */
    private static final String TURN_ID = "turnId";

    /** Optional payload field of a file change whose diff was left out. */
    private static final String DIFF_OMITTED = "diffOmitted";

    /** The only reason a diff is left out today: a generated file such as a lockfile. */
    private static final String GENERATED = "GENERATED";

    /** Largest fingerprint or setting key text. */
    private static final int MAX_TEXT_CHARS = 512;

    /** Accepted client types with their sources and minimum payload fields. */
    private static final Map<String, Entry> ENTRIES = Map.ofEntries(
            Map.entry("CLIENT_LOGOUT", entry(EnumSet.of(AssessmentEventSource.APP),
                    "tokenWiped")),
            Map.entry("APP_FOCUS_LOST", entry(EnumSet.of(AssessmentEventSource.APP),
                    OBSERVED_AT)),
            Map.entry("APP_FOCUS_GAINED", entry(EnumSet.of(AssessmentEventSource.APP),
                    OBSERVED_AT)),
            Map.entry("HEARTBEAT", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "intervalSec", "bufferedEvents")),
            Map.entry("ENV_REPORTED", entry(EnumSet.of(AssessmentEventSource.APP),
                    "appVersion", "os", "dockerVersion", "ideImageDigest", "toolchainImageDigests", "stackHash")),
            Map.entry(FILE_CHANGED, entry(EnumSet.of(AssessmentEventSource.AGENT),
                    PATH, "op", "linesAdded", "linesRemoved")),
            Map.entry("FILE_SNAPSHOT", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    PATH, "contentHash")),
            Map.entry(PTY_COMMAND, entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "command", "cwd", "startedAt")),
            Map.entry("PTY_OUTPUT", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "chunk", "truncated")),
            Map.entry(RUN_STARTED, entry(EnumSet.of(AssessmentEventSource.RUNNER),
                    "runId", "kind", "toolchainAlias", "imageDigest", "command")),
            Map.entry("RUN_FINISHED", entry(EnumSet.of(AssessmentEventSource.RUNNER),
                    "runId", "kind", "toolchainAlias", "imageDigest", "command",
                    "exitCode", "durationMs", "terminatedBy")),
            Map.entry(EGRESS_BLOCKED, entry(EnumSet.of(AssessmentEventSource.RUNNER, AssessmentEventSource.IDE,
                    AssessmentEventSource.APP),
                    "origin", "destinationHost", "destinationPort", "protocol", "count")),
            Map.entry("REDACTION_APPLIED", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "patternIds", "count", "inEventId")),
            Map.entry("BUFFER_RESUMED", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "bufferedCount", "outageStart", "outageEnd", "cause")),
            Map.entry("CAPTURE_INTERRUPTED", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "component")),
            Map.entry("CAPTURE_RESUMED", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "component")),
            Map.entry("EDITOR_COPY", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "file", "range", "characters", "lines", "truncated", TEXT_HASH)),
            Map.entry("EDITOR_PASTE", entry(EnumSet.of(AssessmentEventSource.AGENT),
                    "file", "range", "applied", "originalBytes", "recordedBytes",
                    "truncated", TEXT_HASH, "content", "origin")),
            Map.entry(EDITOR_INSERTION, entry(EnumSet.of(AssessmentEventSource.AGENT),
                    PATH, "insertedChars", "insertedLines", TEXT_HASH, "reason")),
            Map.entry("PREVIEW_WINDOW_OPENED", entry(EnumSet.of(AssessmentEventSource.APP),
                    WINDOW_ID, "port", OBSERVED_AT)),
            Map.entry("PREVIEW_WINDOW_CLOSED", entry(EnumSet.of(AssessmentEventSource.APP),
                    WINDOW_ID, OBSERVED_AT, "openedAt", "durationMs")),
            Map.entry("DEVTOOLS_OPENED", entry(EnumSet.of(AssessmentEventSource.APP),
                    WINDOW_ID, OBSERVED_AT)),
            Map.entry("DEVTOOLS_CLOSED", entry(EnumSet.of(AssessmentEventSource.APP),
                    WINDOW_ID, OBSERVED_AT, "openedAt", "durationMs")),
            Map.entry(BROWSER_CONSOLE_SUMMARY, entry(EnumSet.of(AssessmentEventSource.APP),
                    WINDOW_ID, "errorCount", "warningCount")),
            Map.entry(BROWSER_CONSOLE_LOG, entry(EnumSet.of(AssessmentEventSource.APP),
                    WINDOW_ID, OBSERVED_AT, ENTRIES_FIELD)),
            Map.entry(DEVTOOLS_CONSOLE_COMMAND, entry(EnumSet.of(AssessmentEventSource.APP),
                    WINDOW_ID, OBSERVED_AT, EXPRESSION_FIELD)),
            Map.entry("APP_QUIT", entry(EnumSet.of(AssessmentEventSource.APP),
                    "during", "quitAt")),
            Map.entry(AiEvidenceTypes.IDE_AI_SETTINGS_CHANGED, entry(EnumSet.of(AssessmentEventSource.APP,
                    AssessmentEventSource.AGENT, AssessmentEventSource.IDE),
                    "settingKey", "oldValueHash", "newValueHash", "scope")),
            Map.entry(AiEvidenceTypes.AGENT_EDIT_REVERTED, entry(EnumSet.of(AssessmentEventSource.AGENT,
                    AssessmentEventSource.IDE),
                    PATH, "fingerprint", "linesRemoved", "via")),
            Map.entry(AiEvidenceTypes.AGENT_EDIT_PROPOSED, entry(EnumSet.of(AssessmentEventSource.AGENT,
                    AssessmentEventSource.IDE, AssessmentEventSource.APP),
                    "turnId", "stepId", TOOL_CALL_ID, "toolName", PATH, "patchSha256")),
            Map.entry(AiEvidenceTypes.AGENT_EDIT_RESOLVED, entry(EnumSet.of(AssessmentEventSource.AGENT,
                    AssessmentEventSource.IDE, AssessmentEventSource.APP),
                    "turnId", TOOL_CALL_ID, PATH, "resolution")));

    private AssessmentClientEventCatalog() {
    }

    /**
     * Validates a client event and checks that the consent the student accepted allows it: the AI events of the
     * levelled-assistance phases, and the launcher of a run, need consent version 6.
     *
     * @param event client event envelope
     * @param consentVersion version of the consent accepted for the session
     * @throws IllegalArgumentException when the event is invalid or the consent is too old for it
     */
    public static void validate(ClientEventEnvelope event, int consentVersion) {
        validate(event);
        int required = minimumConsentVersion(event);
        if (consentVersion < required) {
            throw new IllegalArgumentException(
                    "Event type " + event.type() + " requires consent version " + required + " or later");
        }
    }

    /**
     * The oldest consent version under which a client may emit an event.
     *
     * <p>The events of the levelled-assistance phases and the launcher of a run need consent version 6; what the
     * student types in the console of the preview's developer tools needs version 7.
     *
     * @param event client event envelope
     * @return the minimum consent version, 1 when the event has no consent requirement
     */
    public static int minimumConsentVersion(ClientEventEnvelope event) {
        if (DEVTOOLS_CONSOLE_COMMAND.equals(event.type())) {
            return DEVTOOLS_CONSENT_VERSION;
        }
        boolean aiEvent = AiEvidenceTypes.NEW_CLIENT_TYPES.contains(event.type());
        boolean launcher = (RUN_STARTED.equals(event.type()) || PTY_COMMAND.equals(event.type()))
                && event.payload().has(LAUNCHED_BY);
        return aiEvent || launcher ? AiEvidenceTypes.AI_CONSENT_VERSION : 1;
    }

    /**
     * Validates the type, the source and the minimum payload of a client event.
     *
     * @param event client event envelope
     * @throws IllegalArgumentException when the event is not a valid catalog entry
     */
    public static void validate(ClientEventEnvelope event) {
        Entry entry = ENTRIES.get(event.type());
        if (entry == null) {
            throw new IllegalArgumentException("Unknown client event type: " + event.type());
        }
        if (!entry.sources().contains(event.source())) {
            throw new IllegalArgumentException(
                    "Event source is not allowed for type " + event.type());
        }
        for (String field : entry.requiredPayloadFields()) {
            if (!event.payload().has(field)) {
                throw new IllegalArgumentException(
                        "Event payload is missing the required field: " + field);
            }
        }
        validateConditionalRules(event);
    }

    /**
     * Rules that depend on the content: the origin of an egress must agree with its source, and a
     * console summary describes a bounded list of errors.
     *
     * @param event client event envelope already checked against its catalog entry
     * @throws IllegalArgumentException when a content-dependent rule is broken
     */
    private static void validateConditionalRules(ClientEventEnvelope event) {
        String type = event.type();
        if (EGRESS_BLOCKED.equals(type)) {
            boolean previewOrigin = PREVIEW_ORIGIN.equals(event.payload().path(ORIGIN_FIELD).asString(""));
            boolean appSource = event.source() == AssessmentEventSource.APP;
            if (previewOrigin != appSource) {
                throw new IllegalArgumentException(
                        "EGRESS_BLOCKED is sourced APP exactly when its origin is " + PREVIEW_ORIGIN);
            }
        } else if (FILE_CHANGED.equals(type)) {
            validateFileChange(event.payload());
        } else if (EDITOR_INSERTION.equals(type)) {
            validateInsertion(event.payload());
        } else if (BROWSER_CONSOLE_LOG.equals(type)) {
            validateConsoleLog(event.payload());
        } else if (DEVTOOLS_CONSOLE_COMMAND.equals(type)) {
            validateDevtoolsCommand(event.payload());
        } else if (RUN_STARTED.equals(type) || PTY_COMMAND.equals(type) || AiEvidenceTypes.NEW_CLIENT_TYPES.contains(type)) {
            validateAiEvent(type, event.payload());
        } else if (BROWSER_CONSOLE_SUMMARY.equals(type) && event.payload().has(ERRORS_FIELD)) {
            JsonNode errors = event.payload().get(ERRORS_FIELD);
            if (!errors.isArray() || errors.size() > MAX_CONSOLE_ERRORS) {
                throw new IllegalArgumentException(
                        "errors must be an array of at most " + MAX_CONSOLE_ERRORS + " entries");
            }
        }
    }

    /**
     * A console log batch is a bounded list of messages: at least one and at most {@value #MAX_LOG_ENTRIES}, each
     * with a known level, a message of one line of at most {@value #MAX_LOG_MESSAGE_CHARS} characters and how many
     * times it appeared; the script path and the line are optional and bounded, and {@code dropped} counts what did
     * not fit.
     *
     * @param payload payload of a BROWSER_CONSOLE_LOG
     * @throws IllegalArgumentException when the list or an entry does not respect those limits
     */
    private static void validateConsoleLog(JsonNode payload) {
        JsonNode entries = payload.get(ENTRIES_FIELD);
        if (!entries.isArray() || entries.isEmpty() || entries.size() > MAX_LOG_ENTRIES) {
            throw new IllegalArgumentException(
                    ENTRIES_FIELD + " must be an array of 1 to " + MAX_LOG_ENTRIES + " entries");
        }
        for (JsonNode entry : entries) {
            validateConsoleLogEntry(entry);
        }
        if (payload.has("dropped") && !isWholeBetween(payload.get("dropped"), 0, MAX_LOG_COUNT)) {
            throw new IllegalArgumentException("dropped must be a whole number from 0 to " + MAX_LOG_COUNT);
        }
    }

    private static void validateConsoleLogEntry(JsonNode entry) {
        if (!LOG_LEVELS.contains(entry.path("level").asString(""))) {
            throw new IllegalArgumentException("level must be one of " + LOG_LEVELS);
        }
        JsonNode message = entry.get("message");
        if (message == null || !message.isString() || message.asString().isBlank()
                || message.asString().length() > MAX_LOG_MESSAGE_CHARS || LINE_BREAK.matcher(message.asString()).find()) {
            throw new IllegalArgumentException("message must be one line of at most " + MAX_LOG_MESSAGE_CHARS
                    + " characters");
        }
        JsonNode count = entry.get("count");
        if (count == null || !isWholeBetween(count, 1, MAX_LOG_COUNT)) {
            throw new IllegalArgumentException("count must be a whole number from 1 to " + MAX_LOG_COUNT);
        }
        JsonNode path = entry.get("sourcePath");
        if (path != null && (!path.isString() || path.asString().length() > MAX_LOG_PATH_CHARS)) {
            throw new IllegalArgumentException("sourcePath must be a text of at most " + MAX_LOG_PATH_CHARS
                    + " characters");
        }
        if (entry.has("line") && !isWholeBetween(entry.get("line"), 0, MAX_LOG_LINE)) {
            throw new IllegalArgumentException("line must be a whole number from 0 to " + MAX_LOG_LINE);
        }
    }

    /**
     * A command typed in the console of the preview's developer tools carries the expression the student ran,
     * already cut and redacted, and optionally the bounded preview of its result: the expression has at most
     * {@value #MAX_EXPRESSION_CHARS} characters, the result type is a known one, the preview has at most
     * {@value #MAX_RESULT_PREVIEW_CHARS} characters, and the flags are booleans. {@code droppedBefore} counts the
     * expressions the client discarded before this one because of its per-minute cap.
     *
     * @param payload payload of a DEVTOOLS_CONSOLE_COMMAND
     * @throws IllegalArgumentException when a value or a bound does not respect those rules
     */
    private static void validateDevtoolsCommand(JsonNode payload) {
        JsonNode expression = payload.get(EXPRESSION_FIELD);
        if (expression == null || !expression.isString() || expression.asString().isBlank()
                || expression.asString().length() > MAX_EXPRESSION_CHARS) {
            throw new IllegalArgumentException(EXPRESSION_FIELD + " must be a text of 1 to "
                    + MAX_EXPRESSION_CHARS + " characters");
        }
        requireOptionalBoolean(payload, "truncated");
        requireOptionalBoolean(payload, "exception");
        if (payload.has("resultType")) {
            requireOneOf(payload.get("resultType"), RESULT_TYPES, "resultType");
        }
        JsonNode preview = payload.get("resultPreview");
        if (preview != null && (!preview.isString() || preview.asString().length() > MAX_RESULT_PREVIEW_CHARS)) {
            throw new IllegalArgumentException("resultPreview must be a text of at most "
                    + MAX_RESULT_PREVIEW_CHARS + " characters");
        }
        if (payload.has("droppedBefore") && !isWholeBetween(payload.get("droppedBefore"), 1, Long.MAX_VALUE)) {
            throw new IllegalArgumentException("droppedBefore must be a whole number of at least 1");
        }
    }

    private static void requireOptionalBoolean(JsonNode payload, String field) {
        if (payload.has(field) && !payload.get(field).isBoolean()) {
            throw new IllegalArgumentException(field + " must be a boolean");
        }
    }

    /**
     * Whether a value is a whole number that fits a long and lies between the bounds, so no accepted value can wrap
     * when it is read.
     *
     * @param value the payload value
     * @param min smallest accepted value
     * @param max largest accepted value
     * @return true when the value is a whole number from {@code min} to {@code max}
     */
    private static boolean isWholeBetween(JsonNode value, long min, long max) {
        return value.isIntegralNumber() && value.canConvertToLong() && value.asLong() >= min
                && value.asLong() <= max;
    }

    /**
     * An insertion states how much text entered the editor and a hash to compare it, never the text:
     * non-negative whole sizes, a bounded path and the one reason defined today.
     *
     * @param payload payload of an EDITOR_INSERTION
     * @throws IllegalArgumentException when a size, the path or the reason is not valid, or the text is present
     */
    private static void validateInsertion(JsonNode payload) {
        for (String field : INSERTION_TEXT_FIELDS) {
            if (payload.has(field)) {
                throw new IllegalArgumentException("EDITOR_INSERTION never carries the inserted text: " + field);
            }
        }
        for (String field : List.of("insertedChars", "insertedLines")) {
            JsonNode size = payload.get(field);
            if (!size.isIntegralNumber() || size.asLong() < 0) {
                throw new IllegalArgumentException(field + " must be a non-negative whole number");
            }
        }
        JsonNode path = payload.get(PATH);
        if (!path.isString() || path.asString().isBlank() || path.asString().length() > MAX_INSERTION_PATH_CHARS) {
            throw new IllegalArgumentException("path must be a text of at most " + MAX_INSERTION_PATH_CHARS
                    + " characters");
        }
        if (!payload.get(TEXT_HASH).isString() || payload.get(TEXT_HASH).asString().isBlank()) {
            throw new IllegalArgumentException("textHash must be a non-empty text");
        }
        if (!NO_KEYBOARD_PASTE.equals(payload.get("reason").asString(""))) {
            throw new IllegalArgumentException("reason must be " + NO_KEYBOARD_PASTE);
        }
    }

    /**
     * A file change may leave its diff out, and then it must say why.
     *
     * @param payload payload of a FILE_CHANGED
     * @throws IllegalArgumentException when the omission reason is not the one defined today
     */
    private static void validateFileChange(JsonNode payload) {
        if (payload.has(DIFF_OMITTED)) {
            requireOneOf(payload.get(DIFF_OMITTED), Set.of(GENERATED), DIFF_OMITTED);
        }
    }

    private static void validateAiEvent(String type, JsonNode payload) {
        if (RUN_STARTED.equals(type)) {
            if (payload.has(LAUNCHED_BY)) {
                requireOneOf(payload.get(LAUNCHED_BY), LAUNCHERS, LAUNCHED_BY);
            }
        } else if (PTY_COMMAND.equals(type)) {
            validateCommand(payload);
        } else if (AiEvidenceTypes.AGENT_EDIT_RESOLVED.equals(type)) {
            requireOneOf(payload.get("resolution"), RESOLUTIONS, "resolution");
            requireText(payload.get(TOOL_CALL_ID), TOOL_CALL_ID);
        } else if (AiEvidenceTypes.AGENT_EDIT_PROPOSED.equals(type)) {
            requireText(payload.get(TOOL_CALL_ID), TOOL_CALL_ID);
        } else if (AiEvidenceTypes.AGENT_EDIT_REVERTED.equals(type)) {
            validateRevert(payload);
        } else {
            requireText(payload.get("settingKey"), "settingKey");
        }
    }

    private static void validateCommand(JsonNode payload) {
        if (payload.has(LAUNCHED_BY)) {
            requireOneOf(payload.get(LAUNCHED_BY), LAUNCHERS, LAUNCHED_BY);
        }
        if (payload.has(TURN_ID)) {
            requireText(payload.get(TURN_ID), TURN_ID);
        }
        if (payload.has(TOOL_CALL_ID)) {
            requireText(payload.get(TOOL_CALL_ID), TOOL_CALL_ID);
        }
    }

    private static void validateRevert(JsonNode payload) {
        requireOneOf(payload.get("via"), REVERT_VIAS, "via");
        requireText(payload.get("fingerprint"), "fingerprint");
        JsonNode removed = payload.get("linesRemoved");
        if (!isWholeBetween(removed, 0, MAX_LOG_COUNT)) {
            throw new IllegalArgumentException("linesRemoved must be a non-negative whole number");
        }
    }

    private static void requireOneOf(JsonNode value, Set<String> allowed, String field) {
        if (value == null || !value.isString() || !allowed.contains(value.asString())) {
            throw new IllegalArgumentException(field + " must be one of " + allowed);
        }
    }

    private static void requireText(JsonNode value, String field) {
        if (value == null || !value.isString() || value.asString().isBlank()
                || value.asString().length() > MAX_TEXT_CHARS) {
            throw new IllegalArgumentException(field + " must be a text of at most " + MAX_TEXT_CHARS
                    + " characters");
        }
    }

    private static Entry entry(Set<AssessmentEventSource> sources, String... requiredPayloadFields) {
        return new Entry(sources, List.of(requiredPayloadFields));
    }

    /**
     * One catalog entry.
     *
     * @param sources sources allowed for the type
     * @param requiredPayloadFields payload fields that must be present
     */
    private record Entry(Set<AssessmentEventSource> sources, List<String> requiredPayloadFields) {
    }
}
