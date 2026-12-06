package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** ING-011: only catalogued client types, sources and minimum payloads are accepted. */
class AssessmentClientEventCatalogTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final UUID EVENT_ID = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a101");
    private static final UUID SESSION_ID = UUID.fromString("d9428888-122b-4a3b-8b5a-55b1e3f6a102");
    private static final String CLIENT_TS = "2026-10-03T12:30:45.123Z";
    private static final String HASH = "0".repeat(64);

    @Test
    void acceptsEveryCataloguedClientTypeFromAnAllowedSource() {
        ObjectNode environment = payload("appVersion", "1.0", "os", "linux", "dockerVersion", "27",
                "ideImageDigest", "sha256:" + HASH, "stackHash", HASH);
        environment.putArray("toolchainImageDigests").add("sha256:" + HASH);
        ObjectNode redaction = payload("count", 1, "inEventId", EVENT_ID.toString());
        redaction.putArray("patternIds").add("token");
        List<ClientEventEnvelope> samples = List.of(
                event("CLIENT_LOGOUT", AssessmentEventSource.APP,
                        payload("tokenWiped", true)),
                event("HEARTBEAT", AssessmentEventSource.AGENT,
                        payload("intervalSec", 20, "bufferedEvents", 0)),
                event("ENV_REPORTED", AssessmentEventSource.APP, environment),
                event("FILE_CHANGED", AssessmentEventSource.AGENT,
                        payload("path", "src/A.java", "op", "MODIFY", "linesAdded", 1, "linesRemoved", 0)),
                event("FILE_SNAPSHOT", AssessmentEventSource.AGENT,
                        payload("path", "src/A.java", "contentHash", HASH)),
                event("PTY_COMMAND", AssessmentEventSource.AGENT,
                        payload("command", "mvn test", "cwd", "/workspace", "startedAt", CLIENT_TS)),
                event("PTY_OUTPUT", AssessmentEventSource.AGENT,
                        payload("chunk", "ok", "truncated", false)),
                event("RUN_STARTED", AssessmentEventSource.RUNNER,
                        payload("runId", "r-1", "kind", "TEST", "toolchainAlias", "java",
                                "imageDigest", "sha256:" + HASH, "command", "mvn test")),
                event("RUN_FINISHED", AssessmentEventSource.RUNNER,
                        payload("runId", "r-1", "kind", "TEST", "toolchainAlias", "java",
                                "imageDigest", "sha256:" + HASH, "command", "mvn test",
                                "exitCode", 0, "durationMs", 1200, "terminatedBy", "EXIT")),
                event("EGRESS_BLOCKED", AssessmentEventSource.RUNNER,
                        payload("origin", "RUNNER", "destinationHost", "evil.example",
                                "destinationPort", 443, "protocol", "tcp", "count", 3)),
                event("EGRESS_BLOCKED", AssessmentEventSource.IDE,
                        payload("origin", "IDE", "destinationHost", "evil.example",
                                "destinationPort", 443, "protocol", "tcp", "count", 1)),
                event("REDACTION_APPLIED", AssessmentEventSource.AGENT, redaction),
                event("BUFFER_RESUMED", AssessmentEventSource.AGENT,
                        payload("bufferedCount", 2, "outageStart", CLIENT_TS, "outageEnd", CLIENT_TS,
                                "cause", "DISK_FULL")),
                event("CAPTURE_INTERRUPTED", AssessmentEventSource.AGENT,
                        payload("component", "pty")),
                event("CAPTURE_RESUMED", AssessmentEventSource.AGENT,
                        payload("component", "pty")),
                event("EDITOR_COPY", AssessmentEventSource.AGENT,
                        payload("file", "src/A.java", "characters", 10, "lines", 1, "truncated", false,
                                "textHash", HASH).set("range", range())),
                event("EDITOR_PASTE", AssessmentEventSource.AGENT,
                        payload("file", "src/A.java", "applied", true, "originalBytes", 10, "recordedBytes", 10,
                                "truncated", false, "textHash", HASH, "content", "text", "origin", "UNKNOWN")
                                .set("range", range())));

        for (ClientEventEnvelope sample : samples) {
            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(sample), sample.type());
        }
    }

    /**
     * Production regression: the desktop app reports the moments it loses and regains focus (disclosed
     * in consent version 2). A batch carrying them was rejected as malformed and wedged the client.
     */
    @Test
    void acceptsAppFocusTransitionsReportedByTheDesktopApp() {
        ClientEventEnvelope lost = event("APP_FOCUS_LOST", AssessmentEventSource.APP,
                payload("observedAt", CLIENT_TS));
        ClientEventEnvelope gained = event("APP_FOCUS_GAINED", AssessmentEventSource.APP,
                payload("observedAt", CLIENT_TS, "lostAt", CLIENT_TS).put("durationMs", 1260));

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(lost));
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(gained));
    }

    @Test
    void rejectsAppFocusFromANonAppSourceOrWithoutObservedAt() {
        ClientEventEnvelope wrongSource = event("APP_FOCUS_LOST", AssessmentEventSource.AGENT,
                payload("observedAt", CLIENT_TS));
        ClientEventEnvelope missingObservedAt = event("APP_FOCUS_GAINED", AssessmentEventSource.APP,
                payload("lostAt", CLIENT_TS));

        assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(wrongSource));
        assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(missingObservedAt));
    }

    @Test
    void rejectsAnUnknownType() {
        ClientEventEnvelope unknown = event("FOO", AssessmentEventSource.AGENT, payload("x", 1));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(unknown));
        assertEquals("Unknown client event type: FOO", exception.getMessage());
    }

    @Test
    void rejectsAServerOnlyTypeClaimedByAClient() {
        ClientEventEnvelope serverOnly = event("GIT_PUSH_ACCEPTED", AssessmentEventSource.RUNNER,
                payload("ref", "refs/heads/main"));

        assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(serverOnly));
    }

    @Test
    void rejectsASourceThatIsNotAllowedForTheType() {
        ClientEventEnvelope wrongSource = event("HEARTBEAT", AssessmentEventSource.APP,
                payload("intervalSec", 20, "bufferedEvents", 0));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(wrongSource));
        assertEquals("Event source is not allowed for type HEARTBEAT", exception.getMessage());
    }

    @Test
    void rejectsAPayloadMissingARequiredField() {
        ClientEventEnvelope missingField = event("HEARTBEAT", AssessmentEventSource.AGENT,
                payload("intervalSec", 20));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(missingField));
        assertEquals("Event payload is missing the required field: bufferedEvents", exception.getMessage());
    }

    /** The preview window events of the web-front stacks, and the shutdown marker the desktop already emits. */
    @Test
    void acceptsThePreviewWindowEventsAndTheShutdownMarkerFromTheApp() {
        List<ClientEventEnvelope> samples = List.of(
                event("PREVIEW_WINDOW_OPENED", AssessmentEventSource.APP,
                        payload("windowId", "w-1", "port", 4200, "observedAt", CLIENT_TS)),
                event("PREVIEW_WINDOW_CLOSED", AssessmentEventSource.APP,
                        payload("windowId", "w-1", "observedAt", CLIENT_TS, "openedAt", CLIENT_TS,
                                "durationMs", 61000)),
                event("DEVTOOLS_OPENED", AssessmentEventSource.APP,
                        payload("windowId", "w-1", "observedAt", CLIENT_TS)),
                event("DEVTOOLS_CLOSED", AssessmentEventSource.APP,
                        payload("windowId", "w-1", "observedAt", CLIENT_TS, "openedAt", CLIENT_TS,
                                "durationMs", 9000)),
                event("BROWSER_CONSOLE_SUMMARY", AssessmentEventSource.APP,
                        payload("windowId", "w-1", "errorCount", 0, "warningCount", 2)),
                event("APP_QUIT", AssessmentEventSource.APP,
                        payload("during", "ATTEMPT", "quitAt", CLIENT_TS)));

        for (ClientEventEnvelope sample : samples) {
            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(sample), sample.type());
        }
    }

    @Test
    void rejectsPreviewWindowEventsFromAnySourceButTheApp() {
        for (AssessmentEventSource source : List.of(AssessmentEventSource.AGENT, AssessmentEventSource.IDE,
                AssessmentEventSource.RUNNER)) {
            ClientEventEnvelope forged = event("DEVTOOLS_OPENED", source,
                    payload("windowId", "w-1", "observedAt", CLIENT_TS));

            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(forged));
        }
    }

    @Test
    void rejectsAPreviewWindowEventMissingARequiredField() {
        ClientEventEnvelope noDuration = event("DEVTOOLS_CLOSED", AssessmentEventSource.APP,
                payload("windowId", "w-1", "observedAt", CLIENT_TS, "openedAt", CLIENT_TS));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(noDuration));
        assertEquals("Event payload is missing the required field: durationMs", exception.getMessage());
    }

    @Test
    void acceptsAConsoleSummaryWithUpToFiveDescribedErrors() {
        ObjectNode summary = payload("windowId", "w-1", "errorCount", 7, "warningCount", 0);
        for (int index = 0; index < 5; index++) {
            summary.withArray("errors").add(MAPPER.createObjectNode()
                    .put("message", "TypeError: x is undefined").put("sourcePath", "/main.js").put("count", 2));
        }

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(
                event("BROWSER_CONSOLE_SUMMARY", AssessmentEventSource.APP, summary)));
    }

    @Test
    void rejectsAConsoleSummaryWithMoreThanFiveErrorsOrANonArrayList() {
        ObjectNode tooMany = payload("windowId", "w-1", "errorCount", 9, "warningCount", 0);
        for (int index = 0; index < 6; index++) {
            tooMany.withArray("errors").add(MAPPER.createObjectNode().put("message", "boom"));
        }
        ObjectNode notAnArray = payload("windowId", "w-1", "errorCount", 1, "warningCount", 0);
        notAnArray.put("errors", "boom");

        assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                event("BROWSER_CONSOLE_SUMMARY", AssessmentEventSource.APP, tooMany)));
        assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                event("BROWSER_CONSOLE_SUMMARY", AssessmentEventSource.APP, notAnArray)));
    }

    private static ObjectNode logEntry(String level, String message, int count) {
        return MAPPER.createObjectNode().put("level", level).put("message", message).put("count", count);
    }

    private ClientEventEnvelope consoleLog(ObjectNode payload) {
        return event("BROWSER_CONSOLE_LOG", AssessmentEventSource.APP, payload);
    }

    @Test
    void acceptsAConsoleLogBatchWithItsOptionalFields() {
        ObjectNode batch = payload("windowId", "w-1", "observedAt", CLIENT_TS).put("dropped", 4);
        batch.withArray("entries").add(logEntry("log", "ready", 1))
                .add(logEntry("error", "TypeError: x is undefined", 3).put("sourcePath", "/main.js").put("line", 42));

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(consoleLog(batch)));
    }

    @Test
    void acceptsConsoleLogMessageAndSourcePathExactlyAtTheirLimits() {
        ObjectNode batch = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        batch.withArray("entries").add(logEntry("log", "m".repeat(300), 1).put("sourcePath", "p".repeat(512)));

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(consoleLog(batch)));

        ObjectNode longMessage = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        longMessage.withArray("entries").add(logEntry("log", "m".repeat(301), 1));
        assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(consoleLog(longMessage)));

        ObjectNode longPath = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        longPath.withArray("entries").add(logEntry("log", "m", 1).put("sourcePath", "p".repeat(513)));
        assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(consoleLog(longPath)));
    }

    @Test
    void acceptsAnInsertionWithZeroSizesAndAPathExactlyAtTheLimit() {
        ObjectNode atLimit = insertion().put("insertedChars", 0).put("insertedLines", 0)
                .put("path", "p".repeat(1024));

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(
                event("EDITOR_INSERTION", AssessmentEventSource.AGENT, atLimit)));

        ObjectNode tooLong = insertion().put("path", "p".repeat(1025));
        assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                event("EDITOR_INSERTION", AssessmentEventSource.AGENT, tooLong)));
    }

    @Test
    void acceptsAConsoleLogBatchOfExactlyTwentyEntries() {
        ObjectNode batch = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        for (int index = 0; index < 20; index++) {
            batch.withArray("entries").add(logEntry("info", "m" + index, 1));
        }

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(consoleLog(batch)));
    }

    @Test
    void rejectsAConsoleLogBatchFromAnySourceButTheApp() {
        for (AssessmentEventSource source : List.of(AssessmentEventSource.AGENT, AssessmentEventSource.IDE,
                AssessmentEventSource.RUNNER)) {
            ObjectNode batch = payload("windowId", "w-1", "observedAt", CLIENT_TS);
            batch.withArray("entries").add(logEntry("log", "ready", 1));

            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                    event("BROWSER_CONSOLE_LOG", source, batch)));
        }
    }

    @Test
    void rejectsAConsoleLogBatchWithoutEntriesOrWithTooManyOrNotAnArray() {
        ObjectNode empty = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        empty.withArray("entries");
        ObjectNode tooMany = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        for (int index = 0; index < 21; index++) {
            tooMany.withArray("entries").add(logEntry("log", "m" + index, 1));
        }
        ObjectNode notAnArray = payload("windowId", "w-1", "observedAt", CLIENT_TS, "entries", "boom");
        ObjectNode missing = payload("windowId", "w-1", "observedAt", CLIENT_TS);

        for (ObjectNode bad : List.of(empty, tooMany, notAnArray)) {
            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(consoleLog(bad)));
        }
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(consoleLog(missing)));
        assertEquals("Event payload is missing the required field: entries", exception.getMessage());
    }

    @Test
    void rejectsAConsoleLogEntryThatBreaksItsLimits() {
        ObjectNode badLevel = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        badLevel.withArray("entries").add(logEntry("fatal", "x", 1));
        ObjectNode longMessage = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        longMessage.withArray("entries").add(logEntry("log", "x".repeat(301), 1));
        ObjectNode twoLines = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        twoLines.withArray("entries").add(logEntry("log", "a\nb", 1));
        ObjectNode blank = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        blank.withArray("entries").add(logEntry("log", " ", 1));
        ObjectNode noMessage = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        noMessage.withArray("entries").add(MAPPER.createObjectNode().put("level", "log").put("count", 1));
        ObjectNode zeroCount = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        zeroCount.withArray("entries").add(logEntry("log", "x", 0));
        ObjectNode noCount = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        noCount.withArray("entries").add(MAPPER.createObjectNode().put("level", "log").put("message", "x"));
        ObjectNode longPath = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        longPath.withArray("entries").add(logEntry("log", "x", 1).put("sourcePath", "p".repeat(513)));
        ObjectNode badPath = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        badPath.withArray("entries").add(logEntry("log", "x", 1).put("sourcePath", 7));
        ObjectNode negativeLine = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        negativeLine.withArray("entries").add(logEntry("log", "x", 1).put("line", -1));
        ObjectNode negativeDropped = payload("windowId", "w-1", "observedAt", CLIENT_TS).put("dropped", -1);
        negativeDropped.withArray("entries").add(logEntry("log", "x", 1));

        for (ObjectNode bad : List.of(badLevel, longMessage, twoLines, blank, noMessage, zeroCount, noCount,
                longPath, badPath, negativeLine, negativeDropped)) {
            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(consoleLog(bad)));
        }
    }

    @Test
    void acceptsTheLargestCountsAndLinesOfAConsoleLogAndRejectsAnythingAbove() {
        ObjectNode atTheBound = payload("windowId", "w-1", "observedAt", CLIENT_TS).put("dropped", 1_000_000);
        atTheBound.withArray("entries").add(logEntry("log", "x", 1_000_000).put("line", 10_000_000));
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(consoleLog(atTheBound)));

        ObjectNode countAboveInt = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        countAboveInt.withArray("entries").add(logEntry("log", "x", 1).put("count", 2_147_483_648L));
        ObjectNode countAboveBound = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        countAboveBound.withArray("entries").add(logEntry("log", "x", 1_000_001));
        ObjectNode countBeyondLong = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        countBeyondLong.withArray("entries").add(logEntry("log", "x", 1)
                .put("count", new java.math.BigInteger("36893488147419103233")));
        ObjectNode droppedAboveBound = payload("windowId", "w-1", "observedAt", CLIENT_TS).put("dropped", 1_000_001);
        droppedAboveBound.withArray("entries").add(logEntry("log", "x", 1));
        ObjectNode lineAboveBound = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        lineAboveBound.withArray("entries").add(logEntry("log", "x", 1).put("line", 10_000_001));
        ObjectNode fractionalCount = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        fractionalCount.withArray("entries").add(logEntry("log", "x", 1).put("count", 1.5));

        for (ObjectNode bad : List.of(countAboveInt, countAboveBound, countBeyondLong, droppedAboveBound,
                lineAboveBound, fractionalCount)) {
            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(consoleLog(bad)));
        }
    }

    @Test
    void rejectsEveryLineTerminatorInAConsoleLogMessage() {
        for (String terminator : List.of("\n", "\r", "\r\n", "\u0085", "\u2028", "\u2029")) {
            ObjectNode batch = payload("windowId", "w-1", "observedAt", CLIENT_TS);
            batch.withArray("entries").add(logEntry("log", "first" + terminator + "second", 1));

            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                    consoleLog(batch)), "terminator " + (int) terminator.charAt(0));
        }
        ObjectNode tabbed = payload("windowId", "w-1", "observedAt", CLIENT_TS);
        tabbed.withArray("entries").add(logEntry("log", "a\tb", 1));
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(consoleLog(tabbed)));
    }

    @Test
    void acceptsAnEgressBlockedFromThePreviewSourcedByTheApp() {
        ClientEventEnvelope previewEgress = event("EGRESS_BLOCKED", AssessmentEventSource.APP,
                payload("origin", "PREVIEW", "destinationHost", "evil.example", "destinationPort", 443,
                        "protocol", "https", "count", 2));

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(previewEgress));
    }

    @Test
    void rejectsAnEgressWhoseOriginAndSourceDisagree() {
        ClientEventEnvelope appWithRunnerOrigin = event("EGRESS_BLOCKED", AssessmentEventSource.APP,
                payload("origin", "RUNNER", "destinationHost", "evil.example", "destinationPort", 443,
                        "protocol", "tcp", "count", 1));
        ClientEventEnvelope runnerWithPreviewOrigin = event("EGRESS_BLOCKED", AssessmentEventSource.RUNNER,
                payload("origin", "PREVIEW", "destinationHost", "evil.example", "destinationPort", 443,
                        "protocol", "tcp", "count", 1));

        assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(appWithRunnerOrigin));
        assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(runnerWithPreviewOrigin));
    }

    private ObjectNode insertion() {
        return MAPPER.createObjectNode().put("path", "src/A.java").put("insertedChars", 900)
                .put("insertedLines", 30).put("textHash", HASH).put("reason", "NO_KEYBOARD_PASTE");
    }

    @Test
    void acceptsALargeInsertionFromTheAgentWithoutItsText() {
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(
                event("EDITOR_INSERTION", AssessmentEventSource.AGENT, insertion())));
    }

    @Test
    void rejectsAnInsertionFromAnotherSourceOrMissingAField() {
        assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                event("EDITOR_INSERTION", AssessmentEventSource.APP, insertion())));
        ObjectNode withoutHash = insertion();
        withoutHash.remove("textHash");
        assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                event("EDITOR_INSERTION", AssessmentEventSource.AGENT, withoutHash)));
    }

    @Test
    void rejectsAnInsertionThatCarriesTheInsertedText() {
        for (String field : new String[] {"content", "text", "insertedText"}) {
            ObjectNode withText = insertion().put(field, "secret");
            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                    event("EDITOR_INSERTION", AssessmentEventSource.AGENT, withText)), field);
        }
    }

    @Test
    void rejectsAnInsertionWithInvalidSizesPathHashOrReason() {
        ObjectNode negative = insertion().put("insertedChars", -1);
        ObjectNode fractional = insertion().put("insertedLines", 1.5);
        ObjectNode textual = insertion().put("insertedChars", "900");
        ObjectNode blankPath = insertion().put("path", " ");
        ObjectNode longPath = insertion().put("path", "a".repeat(1025));
        ObjectNode numericPath = insertion().put("path", 7);
        ObjectNode emptyHash = insertion().put("textHash", "");
        ObjectNode numericHash = insertion().put("textHash", 7);
        ObjectNode otherReason = insertion().put("reason", "SOMETHING_ELSE");
        for (ObjectNode invalid : List.of(negative, fractional, textual, blankPath, longPath, numericPath,
                emptyHash, numericHash, otherReason)) {
            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                    event("EDITOR_INSERTION", AssessmentEventSource.AGENT, invalid)), invalid.toString());
        }
    }

    @Test
    void aRunOfADevServerMayCarryItsServerPortWithoutChangingTheMinimumPayload() {
        ObjectNode started = payload("runId", "r-2", "kind", "RUN", "toolchainAlias", "node",
                "imageDigest", "sha256:" + HASH, "command", "ng serve", "serverPort", 4200);
        ObjectNode finished = payload("runId", "r-2", "kind", "RUN", "toolchainAlias", "node",
                "imageDigest", "sha256:" + HASH, "command", "ng serve", "exitCode", 0, "durationMs", 1000,
                "terminatedBy", "CANCELLED", "serverPort", 4200);

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(
                event("RUN_STARTED", AssessmentEventSource.RUNNER, started)));
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(
                event("RUN_FINISHED", AssessmentEventSource.RUNNER, finished)));
    }

    @Test
    void agentCommandWithLauncherNeedsConsentSix() {
        ClientEventEnvelope command = agentCommand("AGENT");

        assertEquals(6, AssessmentClientEventCatalog.minimumConsentVersion(command));
        assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(command, 5));
    }

    @Test
    void agentCommandWithLauncherIsAcceptedUnderSix() {
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(agentCommand("AGENT"), 6));
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(agentCommand("STUDENT"), 6));
        assertEquals(1, AssessmentClientEventCatalog.minimumConsentVersion(event("PTY_COMMAND",
                AssessmentEventSource.AGENT, payload("command", "ls", "cwd", "/w", "startedAt", CLIENT_TS))));
    }

    @Test
    void unknownLauncherIsRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(agentCommand("ROBOT"), 6));
    }

    @Test
    void commandTurnAndToolCallIdMustBeTexts() {
        ObjectNode blank = payload("command", "ls", "cwd", "/w", "startedAt", CLIENT_TS, "launchedBy", "AGENT",
                "turnId", " ");
        assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                event("PTY_COMMAND", AssessmentEventSource.AGENT, blank), 6));
    }

    @Test
    void generatedFileChangeWithoutDiffIsAccepted() {
        ObjectNode change = payload("op", "MODIFY", "path", "package-lock.json", "linesAdded", 400,
                "linesRemoved", 2, "diffOmitted", "GENERATED");

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(
                event("FILE_CHANGED", AssessmentEventSource.AGENT, change)));
    }

    @Test
    void unknownDiffOmittedReasonIsRejected() {
        ObjectNode change = payload("op", "MODIFY", "path", "a.txt", "linesAdded", 1, "linesRemoved", 0,
                "diffOmitted", "BORED");

        assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                event("FILE_CHANGED", AssessmentEventSource.AGENT, change)));
    }

    private ClientEventEnvelope agentCommand(String launcher) {
        return event("PTY_COMMAND", AssessmentEventSource.AGENT, payload("command", "tpi-run dotnet run",
                "cwd", "/w", "startedAt", CLIENT_TS, "launchedBy", launcher, "turnId", "t-1", "toolCallId", "c-1"));
    }

    private ClientEventEnvelope devtoolsCommand(ObjectNode payload) {
        return event("DEVTOOLS_CONSOLE_COMMAND", AssessmentEventSource.APP, payload);
    }

    private ObjectNode devtoolsPayload() {
        ObjectNode node = MAPPER.createObjectNode().put("windowId", "w-1").put("observedAt", CLIENT_TS)
                .put("expression", "window.answer * 2");
        return node;
    }

    @Test
    void acceptsADevtoolsConsoleCommandWithItsOptionalFields() {
        ObjectNode command = devtoolsPayload().put("truncated", true).put("resultType", "number")
                .put("resultPreview", "42").put("exception", false).put("droppedBefore", 3);
        ObjectNode failed = devtoolsPayload().put("expression", "throw new Error('x')")
                .put("resultType", "undefined").put("resultPreview", "Error: x").put("exception", true);

        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(devtoolsCommand(command)));
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(devtoolsCommand(failed)));
    }

    @Test
    void acceptsTheLargestExpressionAndResultPreviewOfADevtoolsConsoleCommandAndEveryResultType() {
        ObjectNode atLimit = MAPPER.createObjectNode().put("windowId", "w-1").put("observedAt", CLIENT_TS)
                .put("expression", "e".repeat(2000)).put("resultPreview", "r".repeat(300));
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(devtoolsCommand(atLimit)));

        for (String resultType : List.of("string", "number", "boolean", "undefined", "object", "function",
                "symbol", "bigint")) {
            ObjectNode typed = devtoolsPayload().put("resultType", resultType);
            assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(devtoolsCommand(typed)), resultType);
        }
    }

    @Test
    void rejectsADevtoolsConsoleCommandFromAnySourceButTheApp() {
        for (AssessmentEventSource source : List.of(AssessmentEventSource.AGENT, AssessmentEventSource.IDE,
                AssessmentEventSource.RUNNER)) {
            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                    event("DEVTOOLS_CONSOLE_COMMAND", source, devtoolsPayload())));
        }
    }

    @Test
    void rejectsADevtoolsConsoleCommandMissingItsExpression() {
        ObjectNode missing = MAPPER.createObjectNode().put("windowId", "w-1").put("observedAt", CLIENT_TS);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(devtoolsCommand(missing)));
        assertEquals("Event payload is missing the required field: expression", exception.getMessage());
    }

    @Test
    void rejectsADevtoolsConsoleCommandThatBreaksItsLimits() {
        ObjectNode blankExpression = devtoolsPayload().put("expression", " ");
        ObjectNode longExpression = devtoolsPayload().put("expression", "e".repeat(2001));
        ObjectNode numericExpression = devtoolsPayload().put("expression", 7);
        ObjectNode textTruncated = devtoolsPayload().put("truncated", "yes");
        ObjectNode numericException = devtoolsPayload().put("exception", 1);
        ObjectNode unknownResultType = devtoolsPayload().put("resultType", "array");
        ObjectNode numericResultType = devtoolsPayload().put("resultType", 7);
        ObjectNode longPreview = devtoolsPayload().put("resultPreview", "r".repeat(301));
        ObjectNode numericPreview = devtoolsPayload().put("resultPreview", 42);
        ObjectNode zeroDropped = devtoolsPayload().put("droppedBefore", 0);
        ObjectNode fractionalDropped = devtoolsPayload().put("droppedBefore", 1.5);
        ObjectNode beyondLongDropped = devtoolsPayload().put("droppedBefore",
                new java.math.BigInteger("36893488147419103233"));

        for (ObjectNode bad : List.of(blankExpression, longExpression, numericExpression, textTruncated,
                numericException, unknownResultType, numericResultType, longPreview, numericPreview, zeroDropped,
                fractionalDropped, beyondLongDropped)) {
            assertThrows(IllegalArgumentException.class, () -> AssessmentClientEventCatalog.validate(
                    devtoolsCommand(bad)));
        }
    }

    @Test
    void aDevtoolsConsoleCommandNeedsConsentSeven() {
        ClientEventEnvelope command = devtoolsCommand(devtoolsPayload());

        assertEquals(7, AssessmentClientEventCatalog.minimumConsentVersion(command));
        assertDoesNotThrow(() -> AssessmentClientEventCatalog.validate(command, 7));
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> AssessmentClientEventCatalog.validate(command, 6));
        assertEquals("Event type DEVTOOLS_CONSOLE_COMMAND requires consent version 7 or later",
                exception.getMessage());
    }

    private ClientEventEnvelope event(String type, AssessmentEventSource source, JsonNode payload) {
        return new ClientEventEnvelope(EVENT_ID, SESSION_ID, AssessmentStream.CLIENT, 1, CLIENT_TS,
                type, 1, payload, HASH, HASH, HASH, source);
    }

    private ObjectNode payload(Object... keyValues) {
        ObjectNode node = MAPPER.createObjectNode();
        for (int index = 0; index < keyValues.length; index += 2) {
            node.put((String) keyValues[index], String.valueOf(keyValues[index + 1]));
        }
        return node;
    }

    private ObjectNode range() {
        return MAPPER.createObjectNode().put("startLine", 1).put("startColumn", 1)
                .put("endLine", 1).put("endColumn", 5);
    }
}
