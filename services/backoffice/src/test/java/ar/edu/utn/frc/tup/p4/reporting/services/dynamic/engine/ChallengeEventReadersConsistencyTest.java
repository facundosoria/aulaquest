package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeFormatProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.ChallengeOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.ChallengeOutcomeParser;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.ChallengeVerdict;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Passes the same T03 event through the two readers of the service: the
 * one of the report engine ({@link AttemptFactParser}) and the one of the
 * read model projector ({@link ChallengeOutcomeParser}). In the formats
 * both support they must agree, or a report and the teacher panel would
 * count the same attempt differently. The formats where they differ today
 * are pinned at the end, so a change in either reader has to be decided.
 */
@Tag("unit")
class ChallengeEventReadersConsistencyTest {

    private static final String COMPLETED = "CHALLENGE_COMPLETED";

    private static final String ABORTED = "CHALLENGE_ABORTED";

    private static final OffsetDateTime OCCURRED_AT = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);

    /** Legacy format in English (CONTRATOS_JSON 4.1): result is a text. */
    private static final String LEGACY_ENGLISH =
            "{\"studentId\":\"u-1\",\"courseId\":\"c-1\",\"result\":\"APROBADO\"}";

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Both readers share it, as in the application. */
    private final ChallengeFormatProperties formatProperties = new ChallengeFormatProperties();

    private final AttemptFactParser engineReader = new AttemptFactParser(objectMapper, formatProperties);

    private final ChallengeOutcomeParser projectorReader = new ChallengeOutcomeParser(objectMapper, formatProperties);

    // The test events are dated 2026-10-01, so with this cutover they predate it and
    // both readers also try the old names. The tests about a live event clear it.
    @BeforeEach
    void setUp() {
        formatProperties.setV8Cutover(Instant.parse("2026-10-12T00:00:00Z"));
    }

    /** Contract v8: snake_case ids and a nested result. */
    private static String contract(String status) {
        return "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"result\":{\"status\":\"" + status + "\"}}";
    }

    /** Engine format of 2026-10-04 to v8: camelCase ids and a nested result, kept in the stored history. */
    private static String camelCase(String status) {
        return "{\"userId\":\"u-1\",\"courseId\":\"c-1\",\"result\":{\"status\":\"" + status + "\"}}";
    }

    private static String legacy(String resultado) {
        return "{\"studentId\":\"u-1\",\"courseId\":\"c-1\",\"resultado\":\"" + resultado + "\"}";
    }

    private static Stream<Arguments> formatsBothReadersSupport() {
        return Stream.of(
                arguments("contract result.status APPROVED", COMPLETED, contract("APPROVED"), "APPROVED"),
                arguments("contract result.status DISAPPROVE", COMPLETED, contract("DISAPPROVE"), "DISAPPROVED"),
                arguments("contract status in lower case", COMPLETED, contract("approved"), "APPROVED"),
                arguments("contract status unknown", COMPLETED, contract("PENDING"), "NONE"),
                arguments("contract without status", COMPLETED, "{\"id_user\":\"u-1\",\"id_course\":\"c-1\"}",
                        "NONE"),
                arguments("before v8: camelCase ids", COMPLETED, camelCase("DISAPPROVE"), "DISAPPROVED"),
                arguments("before v8: camelCase ids without status", COMPLETED,
                        "{\"userId\":\"u-1\",\"courseId\":\"c-1\"}", "NONE"),
                arguments("legacy resultado APROBADO", COMPLETED, legacy("APROBADO"), "APPROVED"),
                arguments("legacy resultado DESAPROBADO", COMPLETED, legacy("DESAPROBADO"), "DISAPPROVED"),
                arguments("legacy resultado REPROBADO", COMPLETED, legacy("REPROBADO"), "DISAPPROVED"),
                arguments("halfway migration: nested result, legacy ids", COMPLETED,
                        "{\"studentId\":\"u-1\",\"courseId\":\"c-1\",\"result\":{\"status\":\"DISAPPROVE\"}}",
                        "DISAPPROVED"),
                arguments("both names sent: the v8 one wins", COMPLETED,
                        "{\"id_user\":\"u-1\",\"userId\":\"u-old\",\"id_course\":\"c-1\",\"courseId\":\"c-old\","
                                + "\"result\":{\"status\":\"DISAPPROVE\"},\"resultado\":\"APROBADO\"}",
                        "DISAPPROVED"),
                arguments("blank result.status: the legacy resultado fills it", COMPLETED,
                        "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"result\":{\"status\":\" \"},"
                                + "\"resultado\":\"APROBADO\"}",
                        "APPROVED"),
                arguments("aborted attempt, even with a status", ABORTED, contract("APPROVED"), "NONE"));
    }

    private Optional<AttemptFact> readByTheEngine(String eventType, String payload) {
        return engineReader.parse("evt-1", eventType, OCCURRED_AT.toInstant(), payload);
    }

    private Optional<ChallengeOutcome> readByTheProjector(String eventType, String payload) {
        IngestedEvent event = new IngestedEvent();
        event.setEventId("evt-1");
        event.setEventType(eventType);
        event.setOccurredAt(OCCURRED_AT);
        event.setReceivedAt(OCCURRED_AT.plusSeconds(2));
        event.setPayload(payload);
        return projectorReader.parse(event);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formatsBothReadersSupport")
    @DisplayName("parse - supported format: both readers give the same verdict, course and student")
    void parse_formatBothSupport_givesTheSameVerdictCourseAndStudent(String format, String eventType,
            String payload, String verdict) {
        // GIVEN / WHEN
        AttemptFact fact = readByTheEngine(eventType, payload).orElseThrow();
        ChallengeOutcome outcome = readByTheProjector(eventType, payload).orElseThrow();

        // THEN
        assertEquals(verdict, fact.verdict().name());
        assertEquals(verdict, outcome.verdict().name());
        assertEquals("c-1", fact.courseId());
        assertEquals(outcome.courseId(), fact.courseId());
        assertEquals("u-1", fact.studentId());
        assertEquals(outcome.studentId(), fact.studentId());
    }

    // Columns: result members and challenge members, then the expected
    // challenge id, type and last attempt. Both readers settle challenges
    // (the report rates and the read model), so they must read them alike.
    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
        "\"lastAttempt\":true     | \"challengeId\":\"ch-1\",\"challengeType\":\"normal\"  | ch-1 | NORMAL | true",
        "\"last_attempt\":true    | \"challenge_id\":\"ch-1\",\"challenge_type\":\"LLM\"   | ch-1 | LLM    | true",
        "\"lastAttempt\":\"FALSE\" | \"desafioId\":\"ch-1\"                                | ch-1 |        | false",
        "\"attemptNumber\":3,\"maxAttempts\":3     | \"challengeId\":\"ch-1\"              | ch-1 |        | true",
        "\"attempt_number\":2,\"max_attempts\":3   | \"id_challenge\":\"ch-1\"             | ch-1 |        | false",
        "\"lastAttempt\":\"maybe\",\"attemptNumber\":1,\"maxAttempts\":1 | \"challengeId\":\"ch-1\" | ch-1 | | true",
        "\"attemptNumber\":-3,\"maxAttempts\":3    | \"challengeId\":\"ch-1\"              | ch-1 |        | false",
        "\"status\":\"DISAPPROVE\" | \"challengeType\":\"\"                                |      |        | false"
    })
    @DisplayName("parse - both readers give the same challenge id, type and last attempt")
    void parse_challengeData_isReadAlikeByBothReaders(String resultMembers, String challengeMembers,
            String challengeId, String challengeType, boolean lastAttempt) {
        // GIVEN
        String payload = "{\"id_user\":\"u-1\",\"id_course\":\"c-1\"," + challengeMembers
                + ",\"result\":{" + resultMembers + "}}";

        // WHEN
        AttemptFact fact = readByTheEngine(COMPLETED, payload).orElseThrow();
        ChallengeOutcome outcome = readByTheProjector(COMPLETED, payload).orElseThrow();

        // THEN
        assertEquals(challengeId, fact.challengeId());
        assertEquals(challengeId, outcome.challengeId());
        assertEquals(challengeType, fact.challengeType());
        assertEquals(challengeType, outcome.challengeType());
        assertEquals(lastAttempt, fact.lastAttempt());
        assertEquals(lastAttempt, outcome.lastAttempt());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{not json",
        "[]",
        "{}",
        "{\"id_user\":\"u-1\",\"result\":{\"status\":\"APPROVED\"}}",
        "{\"id_course\":\"c-1\",\"result\":{\"status\":\"APPROVED\"}}",
        "{\"id_user\":{\"id\":1},\"id_course\":\"c-1\"}",
        "{\"userId\":\"u-1\",\"result\":{\"status\":\"APPROVED\"}}",
        "{\"courseId\":\"c-1\",\"result\":{\"status\":\"APPROVED\"}}"
    })
    @DisplayName("parse - event without a readable course and student: both readers skip it")
    void parse_unattributableEvent_isSkippedByBothReaders(String payload) {
        // GIVEN / WHEN
        Optional<AttemptFact> fact = readByTheEngine(COMPLETED, payload);
        Optional<ChallengeOutcome> outcome = readByTheProjector(COMPLETED, payload);

        // THEN
        assertTrue(fact.isEmpty());
        assertTrue(outcome.isEmpty());
    }

    // Known difference 1 is gone: both readers take the verdict from ChallengeField.STATUS,
    // which lists the plain-text result among the legacy names. Before the v8 cutover the
    // report and the panel count it alike.
    @Test
    @DisplayName("parse - legacy result as a plain text: both readers read the verdict")
    void parse_resultAsPlainText_bothReadTheVerdict() {
        // GIVEN / WHEN
        AttemptFact fact = readByTheEngine(COMPLETED, LEGACY_ENGLISH).orElseThrow();
        ChallengeOutcome outcome = readByTheProjector(COMPLETED, LEGACY_ENGLISH).orElseThrow();

        // THEN
        assertEquals(AttemptFact.Verdict.APPROVED, fact.verdict());
        assertEquals(ChallengeVerdict.APPROVED, outcome.verdict());
        assertEquals(outcome.courseId(), fact.courseId());
        assertEquals(outcome.studentId(), fact.studentId());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"userId\":\"u-1\",\"courseId\":\"c-1\",\"result\":{\"status\":\"APPROVED\"}}",
        "{\"studentId\":\"u-1\",\"courseId\":\"c-1\",\"resultado\":\"APROBADO\"}"
    })
    @DisplayName("parse - a live event in the old names: both readers skip it")
    void parse_liveEventWithLegacyNames_isSkippedByBothReaders(String payload) {
        // GIVEN: no cutover configured, every event is live
        formatProperties.setV8Cutover(null);

        // WHEN
        Optional<AttemptFact> fact = readByTheEngine(COMPLETED, payload);
        Optional<ChallengeOutcome> outcome = readByTheProjector(COMPLETED, payload);

        // THEN
        assertTrue(fact.isEmpty());
        assertTrue(outcome.isEmpty());
    }

    // Known difference 2. A payload stored as a JSON string is decoded once
    // more by the engine and skipped by the projector, so that student has
    // attempts in a report only if another event created its summary row.
    @Test
    @DisplayName("parse - payload encoded twice: the engine reads it, the projector skips it")
    void parse_payloadEncodedTwice_onlyTheEngineReadsIt() {
        // GIVEN
        String encodedTwice = JsonNodeFactory.instance.textNode(contract("APPROVED")).toString();

        // WHEN
        Optional<AttemptFact> fact = readByTheEngine(COMPLETED, encodedTwice);
        Optional<ChallengeOutcome> outcome = readByTheProjector(COMPLETED, encodedTwice);

        // THEN
        assertEquals(AttemptFact.Verdict.APPROVED, fact.orElseThrow().verdict());
        assertTrue(outcome.isEmpty());
    }
}
