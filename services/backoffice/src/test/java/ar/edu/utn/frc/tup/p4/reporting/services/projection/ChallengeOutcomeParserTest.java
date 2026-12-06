package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeFormatProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
class ChallengeOutcomeParserTest {

    private static final OffsetDateTime OCCURRED_AT = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime RECEIVED_AT = OCCURRED_AT.plusSeconds(2);

    /** CHALLENGE_COMPLETED of contratos-kafka v8 (tpi-engine-challenge#211), payload only. */
    private static final String V8_COMPLETED = """
            {"resources":{"coins":10.0,"xp":50,"add_live":false,"subtract_live":false,"active_item":[]},
             "id_user":"44444444-4444-4444-4444-444444444444",
             "id_course":"22222222-2222-2222-2222-222222222222",
             "id_node":"33333333-3333-3333-3333-333333333333",
             "id_attempt":"55555555-5555-5555-5555-555555555555",
             "challenge_id":"11111111-1111-1111-1111-111111111111","challenge_version":3,
             "challenge_type":"NORMAL","content_type":"THEORETICAL","difficulty":"MEDIUM","mandatory":true,
             "performed_by_user_id":"44444444-4444-4444-4444-444444444444","performed_by_role":"STUDENT",
             "result":{"status":"APPROVED","score":85,"completed_at":"2026-10-11T20:59:58Z","late":false,
                       "attempt_number":1,"resolution_time":312.5,"started_at":"2026-10-11T20:54:45Z",
                       "submitted_at":"2026-10-11T20:59:57Z","approval_threshold":60,"max_attempts":3,
                       "last_attempt":false,"closure_reason":null,"closure_detail":null}}
            """;

    /** CHALLENGE_ABORTED of v8: the same payload with no verdict and a closure reason. */
    private static final String V8_ABORTED = """
            {"resources":{"coins":0.0,"xp":0,"add_live":false,"subtract_live":false,"active_item":[]},
             "id_user":"44444444-4444-4444-4444-444444444444",
             "id_course":"22222222-2222-2222-2222-222222222222",
             "id_node":"33333333-3333-3333-3333-333333333333",
             "id_attempt":"55555555-5555-5555-5555-555555555555",
             "challenge_id":"11111111-1111-1111-1111-111111111111","challenge_version":3,
             "challenge_type":"NORMAL","content_type":"THEORETICAL","difficulty":"MEDIUM","mandatory":true,
             "performed_by_user_id":"44444444-4444-4444-4444-444444444444","performed_by_role":"STUDENT",
             "result":{"status":null,"score":null,"completed_at":"2026-10-11T20:59:58Z","late":false,
                       "attempt_number":1,"resolution_time":null,"started_at":"2026-10-11T20:54:45Z",
                       "submitted_at":null,"approval_threshold":60,"max_attempts":3,
                       "last_attempt":false,"closure_reason":"TIMEOUT","closure_detail":"session expired"}}
            """;

    private static final OffsetDateTime V8_INSTANT = OffsetDateTime.of(2026, 10, 11, 20, 59, 58, 0, ZoneOffset.UTC);

    private ChallengeFormatProperties formatProperties;
    private ChallengeOutcomeParser parser;

    @BeforeEach
    void setUp() {
        formatProperties = mock(ChallengeFormatProperties.class);
        parser = new ChallengeOutcomeParser(new ObjectMapper(), formatProperties);
    }

    /** Marks every event dated like the test ones as predating the v8 cutover. */
    private void stubLegacyEvents() {
        when(formatProperties.isLegacy(OCCURRED_AT.toInstant())).thenReturn(true);
    }

    private static IngestedEvent event(String eventType, String payload) {
        IngestedEvent event = new IngestedEvent();
        event.setEventId("evt-1");
        event.setEventType(eventType);
        event.setOccurredAt(OCCURRED_AT);
        event.setReceivedAt(RECEIVED_AT);
        event.setPayload(payload);
        return event;
    }

    private static String contractPayload(String status, String completedAt) {
        String statusJson = status == null ? "null" : "\"" + status + "\"";
        return """
                {"id_user":"u-1","id_course":"c-1","challenge_id":"ch-1",
                 "result":{"status":%s,"attempt_number":2,"completed_at":"%s"}}
                """.formatted(statusJson, completedAt);
    }

    @Test
    @DisplayName("v8 APPROVED: reads id_user, id_course and result.completed_at")
    void parse_contractFormatApproved_returnsApprovedWithCompletedAt() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("APPROVED", "2026-10-01T11:50:00Z")));

        // THEN
        assertEquals(Optional.of(new ChallengeOutcome("c-1", "u-1", "ch-1", null, false, ChallengeVerdict.APPROVED,
                OffsetDateTime.of(2026, 10, 1, 11, 50, 0, 0, ZoneOffset.UTC), false)), outcome);
    }

    @Test
    @DisplayName("Contract format DISAPPROVE (as T03 spells it) counts as a failure")
    void parse_contractFormatDisapprove_returnsDisapproved() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("DISAPPROVE", "2026-10-01T11:50:00Z")));

        // THEN
        assertEquals(ChallengeVerdict.DISAPPROVED, outcome.orElseThrow().verdict());
    }

    @Test
    @DisplayName("CHALLENGE_ABORTED has no verdict, only activity")
    void parse_abortedWithNullStatus_returnsNoneVerdict() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_ABORTED,
                contractPayload(null, "2026-10-01T11:50:00Z")));

        // THEN
        assertEquals(ChallengeVerdict.NONE, outcome.orElseThrow().verdict());
    }

    @Test
    @DisplayName("An aborted attempt never counts, even if it carries a status")
    void parse_abortedWithStatus_stillReturnsNoneVerdict() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_ABORTED,
                contractPayload("APPROVED", "2026-10-01T11:50:00Z")));

        // THEN
        assertEquals(ChallengeVerdict.NONE, outcome.orElseThrow().verdict());
    }

    @Test
    @DisplayName("Before the cutover, the legacy format (resultado, studentId, courseId) is read, dated by the envelope")
    void parse_legacyFormatAprobado_returnsApprovedAtOccurredAt() {
        stubLegacyEvents();

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"studentId\":\"u-2\",\"courseId\":\"c-2\",\"resultado\":\"aprobado\"}"));

        // THEN
        assertEquals(Optional.of(new ChallengeOutcome("c-2", "u-2", ChallengeVerdict.APPROVED, OCCURRED_AT)),
                outcome);
    }

    @Test
    @DisplayName("Legacy DESAPROBADO counts as a failure")
    void parse_legacyFormatDesaprobado_returnsDisapproved() {
        stubLegacyEvents();

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"studentId\":\"u-2\",\"courseId\":\"c-2\",\"resultado\":\"DESAPROBADO\"}"));

        // THEN
        assertEquals(ChallengeVerdict.DISAPPROVED, outcome.orElseThrow().verdict());
    }

    @Test
    @DisplayName("An unknown status is activity only, never a pass or a failure")
    void parse_unknownStatus_returnsNoneVerdict() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("PENDING", "2026-10-01T11:50:00Z")));

        // THEN
        assertEquals(ChallengeVerdict.NONE, outcome.orElseThrow().verdict());
    }

    @Test
    @DisplayName("An invalid completed_at falls back to the envelope instant")
    void parse_invalidCompletedAt_fallsBackToOccurredAt() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("APPROVED", "yesterday")));

        // THEN
        assertEquals(OCCURRED_AT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("A completed_at after the receipt is capped to it, so a skewed clock never freezes the activity")
    void parse_completedAtAfterReceipt_isCappedToReceivedAt() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("APPROVED", "2026-12-31T00:00:00Z")));

        // THEN
        assertEquals(RECEIVED_AT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("A producer clock running ahead moves the envelope too: only the receipt bounds the activity")
    void parse_envelopeAndCompletedAtAhead_isCappedToReceivedAt() {
        // GIVEN: T03's clock is three hours ahead, in the envelope and in the result
        IngestedEvent ahead = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("APPROVED", RECEIVED_AT.plusHours(3).toString()));
        ahead.setOccurredAt(RECEIVED_AT.plusHours(3));

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(ahead);

        // THEN
        assertEquals(RECEIVED_AT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("A legacy event dated by an envelope ahead of the receipt is capped too")
    void parse_legacyEnvelopeAhead_isCappedToReceivedAt() {
        when(formatProperties.isLegacy(RECEIVED_AT.plusHours(3).toInstant())).thenReturn(true);

        // GIVEN
        IngestedEvent ahead = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"studentId\":\"u-2\",\"courseId\":\"c-2\",\"resultado\":\"APROBADO\"}");
        ahead.setOccurredAt(RECEIVED_AT.plusHours(3));

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(ahead);

        // THEN
        assertEquals(RECEIVED_AT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("A completed_at before the receipt is kept as sent")
    void parse_completedAtBeforeReceipt_isKept() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("APPROVED", OCCURRED_AT.toString())));

        // THEN
        assertEquals(OCCURRED_AT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("Without a completed_at nor an envelope instant the outcome keeps a null instant")
    void parse_noCompletedAtNorOccurredAt_keepsNullInstant() {
        // GIVEN
        IngestedEvent withoutInstant = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_course\":\"c-1\",\"id_user\":\"u-1\"}");
        withoutInstant.setOccurredAt(null);

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(withoutInstant);

        // THEN
        assertTrue(outcome.isPresent());
        assertNull(outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("Without a receipt instant the completed_at is kept as sent")
    void parse_nullReceivedAt_keepsCompletedAt() {
        // GIVEN
        IngestedEvent withoutReceipt = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_course\":\"c-1\",\"id_user\":\"u-1\"}");
        withoutReceipt.setReceivedAt(null);

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(withoutReceipt);

        // THEN
        assertTrue(outcome.isPresent());
        assertEquals(OCCURRED_AT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("Without a student the event cannot be attributed and is skipped")
    void parse_missingStudent_returnsEmpty() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_course\":\"c-1\",\"result\":{\"status\":\"APPROVED\"}}"));

        // THEN
        assertTrue(outcome.isEmpty());
    }

    @Test
    @DisplayName("Blank ids count as missing")
    void parse_blankCourse_returnsEmpty() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-2\",\"id_course\":\"  \",\"result\":{\"status\":\"APPROVED\"}}"));

        // THEN
        assertTrue(outcome.isEmpty());
    }

    @Test
    @DisplayName("Before the cutover, a nested result with the ids at the root under their legacy names is read")
    void parse_nestedResultWithLegacyIds_readsLegacyIds() {
        stubLegacyEvents();

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                """
                {"studentId":"u-3","courseId":"c-3",
                 "result":{"status":"APPROVED","completedAt":"2026-10-01T11:50:00Z"}}
                """));

        // THEN
        assertEquals(Optional.of(new ChallengeOutcome("c-3", "u-3", ChallengeVerdict.APPROVED,
                OffsetDateTime.of(2026, 10, 1, 11, 50, 0, 0, ZoneOffset.UTC))), outcome);
    }

    @Test
    @DisplayName("Before the cutover, v8 ids with the legacy resultado at the root are read")
    void parse_contractIdsWithLegacyResultado_readsResultado() {
        stubLegacyEvents();

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-4\",\"id_course\":\"c-4\",\"resultado\":\"DESAPROBADO\"}"));

        // THEN
        assertEquals(Optional.of(new ChallengeOutcome("c-4", "u-4", ChallengeVerdict.DISAPPROVED, OCCURRED_AT)),
                outcome);
    }

    @Test
    @DisplayName("Before the cutover, a stored event with id_user, id_course and result.completedAt is still read")
    void parse_snakeCaseIdsBeforeTheMigration_readsSnakeCaseIds() {
        stubLegacyEvents();

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                """
                {"id_user":"u-5","id_course":"c-5",
                 "result":{"status":"DISAPPROVE","completedAt":"2026-10-01T11:50:00Z"}}
                """));

        // THEN
        assertEquals(Optional.of(new ChallengeOutcome("c-5", "u-5", ChallengeVerdict.DISAPPROVED,
                OffsetDateTime.of(2026, 10, 1, 11, 50, 0, 0, ZoneOffset.UTC))), outcome);
    }

    @Test
    @DisplayName("Before the cutover, when v8 and legacy names are both sent the v8 one wins")
    void parse_bothNamesPresent_prefersV8Names() {
        // GIVEN
        stubLegacyEvents();

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                """
                {"userId":"u-old","id_user":"u-new","studentId":"u-older","courseId":"c-old","id_course":"c-new",
                 "resultado":"DESAPROBADO","result":{"status":"APPROVED"}}
                """));

        // THEN
        assertEquals(new ChallengeOutcome("c-new", "u-new", ChallengeVerdict.APPROVED, OCCURRED_AT),
                outcome.orElseThrow());
    }

    @Test
    @DisplayName("Unreadable, missing or non-object payloads are skipped without failing")
    void parse_badPayloads_returnEmpty() {
        assertTrue(parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, "{ not json")).isEmpty());
        assertTrue(parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, null)).isEmpty());
        assertTrue(parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, "\"text\"")).isEmpty());
    }

    @Test
    @DisplayName("A lowercase status under the contract result is still normalized to a verdict")
    void parse_lowercaseApprovedUnderContract_isApproved() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("approved", "2026-10-01T11:50:00Z")));

        // THEN
        assertEquals(ChallengeVerdict.APPROVED, outcome.orElseThrow().verdict());
    }

    @Test
    @DisplayName("A completed_at exactly at the receipt instant is kept as sent")
    void parse_completedAtExactlyAtReceipt_isKept() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("APPROVED", RECEIVED_AT.toString())));

        // THEN
        assertEquals(RECEIVED_AT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("Before the cutover, a null v8 id_course falls back to the legacy course_id name")
    void parse_nullContractCourse_fallsBackToLegacyName() {
        stubLegacyEvents();

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_course\":null,\"course_id\":\"c-legacy\",\"userId\":\"u-1\",\"resultado\":\"APROBADO\"}"));

        // THEN
        assertEquals("c-legacy", outcome.orElseThrow().courseId());
    }

    @Test
    @DisplayName("Contract v8 CHALLENGE_COMPLETED, byte for byte, is read with every field and result.completed_at")
    void parse_v8Completed_readsEveryField() {
        // GIVEN: the envelope carries the same instant the Engine puts in result.completed_at
        IngestedEvent completed = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, V8_COMPLETED);
        completed.setOccurredAt(V8_INSTANT);
        completed.setReceivedAt(V8_INSTANT.plusSeconds(2));

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(completed);

        // THEN
        assertEquals(new ChallengeOutcome("22222222-2222-2222-2222-222222222222",
                "44444444-4444-4444-4444-444444444444", "11111111-1111-1111-1111-111111111111", "NORMAL", false,
                ChallengeVerdict.APPROVED, V8_INSTANT, false), outcome.orElseThrow());
    }

    @Test
    @DisplayName("v8 result.completed_at wins over the envelope instant")
    void parse_v8CompletedAt_isNotTheEnvelopeInstant() {
        // GIVEN: the envelope is a minute later than the instant the attempt closed
        IngestedEvent completed = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, V8_COMPLETED);
        completed.setOccurredAt(V8_INSTANT.plusMinutes(1));
        completed.setReceivedAt(V8_INSTANT.plusMinutes(2));

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(completed);

        // THEN
        assertEquals(V8_INSTANT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("Contract v8 CHALLENGE_ABORTED has a null status: activity without verdict, dated by completed_at")
    void parse_v8Aborted_returnsNoneVerdictAtCompletedAt() {
        // GIVEN
        IngestedEvent aborted = event(ChallengeOutcomeParser.CHALLENGE_ABORTED, V8_ABORTED);
        aborted.setOccurredAt(V8_INSTANT);
        aborted.setReceivedAt(V8_INSTANT.plusSeconds(2));

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(aborted);

        // THEN
        assertEquals(new ChallengeOutcome("22222222-2222-2222-2222-222222222222",
                "44444444-4444-4444-4444-444444444444", "11111111-1111-1111-1111-111111111111", "NORMAL", false,
                ChallengeVerdict.NONE, V8_INSTANT, false), outcome.orElseThrow());
    }

    @Test
    @DisplayName("v8 result.last_attempt true marks the last attempt")
    void parse_v8LastAttemptTrue_returnsLastAttempt() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                V8_COMPLETED.replace("\"last_attempt\":false", "\"last_attempt\":true")));

        // THEN
        assertTrue(outcome.orElseThrow().lastAttempt());
    }

    @Test
    @DisplayName("Without last_attempt, an attempt_number that reaches max_attempts is the last one")
    void parse_v8NoLastAttemptFlag_derivesFromAttemptNumber() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u\",\"id_course\":\"c\","
                        + "\"result\":{\"attempt_number\":3,\"max_attempts\":3}}"));

        // THEN
        assertTrue(outcome.orElseThrow().lastAttempt());
    }

    @Test
    @DisplayName("A live event ignores every legacy name: camelCase ids are not attributable")
    void parse_liveEventWithLegacyNames_returnsEmpty() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"userId\":\"u-1\",\"courseId\":\"c-1\",\"resultado\":\"APROBADO\"}"));

        // THEN
        assertTrue(outcome.isEmpty());
    }

    @Test
    @DisplayName("A live event ignores result.completedAt: it is dated by the envelope")
    void parse_liveEventWithCamelCaseCompletedAt_isDatedByEnvelope() {
        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u\",\"id_course\":\"c\","
                        + "\"result\":{\"completedAt\":\"2026-10-01T11:50:00Z\"}}"));

        // THEN
        assertEquals(OCCURRED_AT, outcome.orElseThrow().completedAt());
    }

    @Test
    @DisplayName("The cutover is asked with the envelope instant of the event")
    void parse_anyEvent_asksTheCutoverWithTheEnvelopeInstant() {
        // WHEN
        parser.parse(event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, V8_COMPLETED));

        // THEN
        verify(formatProperties).isLegacy(OCCURRED_AT.toInstant());
    }

    @Test
    @DisplayName("An event without envelope instant is asked as not legacy")
    void parse_nullOccurredAt_asksTheCutoverWithNull() {
        // GIVEN
        IngestedEvent undated = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED, V8_COMPLETED);
        undated.setOccurredAt(null);

        // WHEN
        parser.parse(undated);

        // THEN
        verify(formatProperties).isLegacy((Instant) null);
    }

    @Test
    @DisplayName("Contract resources.subtract_live=true consumes a life")
    void parse_subtractLiveTrue_isReadFromResources() {
        // GIVEN
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{\"subtract_live\":true},"
                        + "\"result\":{\"status\":\"APPROVED\",\"completed_at\":\"2026-10-01T11:50:00Z\"}}");

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event);

        // THEN
        assertTrue(outcome.orElseThrow().subtractLive());
    }

    @Test
    @DisplayName("Contract resources.subtract_live=false spends no life")
    void parse_subtractLiveFalse_isReadFromResources() {
        // GIVEN
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{\"subtract_live\":false},"
                        + "\"result\":{\"status\":\"APPROVED\",\"completed_at\":\"2026-10-01T11:50:00Z\"}}");

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event);

        // THEN
        assertFalse(outcome.orElseThrow().subtractLive());
    }

    @Test
    @DisplayName("Legacy events without resources.subtract_live spend no life")
    void parse_missingSubtractLive_spendsNoLife() {
        // GIVEN
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                contractPayload("APPROVED", "2026-10-01T11:50:00Z"));

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event);

        // THEN
        assertFalse(outcome.orElseThrow().subtractLive());
    }

    @Test
    @DisplayName("An aborted attempt never consumes a life, whatever resources say")
    void parse_abortedWithSubtractLiveTrue_spendsNoLife() {
        // GIVEN
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_ABORTED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{\"subtract_live\":true},"
                        + "\"result\":{\"status\":null}}");

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event);

        // THEN
        assertFalse(outcome.orElseThrow().subtractLive());
    }

    @Test
    @DisplayName("A broken subtract_live value is read as no life spent")
    void parse_subtractLiveNotBoolean_spendsNoLife() {
        // GIVEN
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{\"subtract_live\":\"not-a-boolean\"},"
                        + "\"result\":{\"status\":\"APPROVED\",\"completed_at\":\"2026-10-01T11:50:00Z\"}}");

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event);

        // THEN
        assertFalse(outcome.orElseThrow().subtractLive());
    }

    @Test
    @DisplayName("An empty resources object is read as no life spent")
    void parse_emptyResources_spendsNoLife() {
        // GIVEN
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{},"
                        + "\"result\":{\"status\":\"APPROVED\",\"completed_at\":\"2026-10-01T11:50:00Z\"}}");

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event);

        // THEN
        assertFalse(outcome.orElseThrow().subtractLive());
    }

    @Test
    @DisplayName("Before the cutover, the legacy resources.subtractLive still consumes a life")
    void parse_legacySubtractLiveTrue_isReadBeforeTheCutover() {
        // GIVEN
        stubLegacyEvents();
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{\"subtractLive\":true},"
                        + "\"result\":{\"status\":\"APPROVED\"}}");

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event);

        // THEN
        assertTrue(outcome.orElseThrow().subtractLive());
    }

    @Test
    @DisplayName("A live event ignores the legacy resources.subtractLive")
    void parse_liveSubtractLiveCamelCase_spendsNoLife() {
        // GIVEN
        IngestedEvent event = event(ChallengeOutcomeParser.CHALLENGE_COMPLETED,
                "{\"id_user\":\"u-1\",\"id_course\":\"c-1\",\"resources\":{\"subtractLive\":true},"
                        + "\"result\":{\"status\":\"APPROVED\"}}");

        // WHEN
        Optional<ChallengeOutcome> outcome = parser.parse(event);

        // THEN
        assertFalse(outcome.orElseThrow().subtractLive());
    }
}
