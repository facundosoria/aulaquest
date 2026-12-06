package ar.edu.utn.frc.tup.p4.llm.authoring;

import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthoringStatusEventParserTest {

    private static final UUID EVENT = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID REQUEST = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID COHORT = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID CHALLENGE = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final String TRACEPARENT = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";
    private static final String READY_PAYLOAD = "{\"request_id\":\"" + REQUEST + "\",\"course_cohort_id\":\""
            + COHORT + "\",\"challenge_id\":\"" + CHALLENGE + "\",\"status\":\"READY\","
            + "\"change_set_sha256\":\"" + "a".repeat(64) + "\"}";
    private static final String FAILED_PAYLOAD = "{\"request_id\":\"" + REQUEST + "\",\"course_cohort_id\":\""
            + COHORT + "\",\"challenge_id\":\"" + CHALLENGE + "\",\"status\":\"FAILED\","
            + "\"failure_code\":\"model_error\"}";

    private final AuthoringStatusEventParser parser = new AuthoringStatusEventParser(new ObjectMapper());

    @Test
    void parsesAReadyEvent() {
        var event = parser.parse(record("AUTHORING_CHANGESET_READY", REQUEST.toString(),
                envelope("AUTHORING_CHANGESET_READY", READY_PAYLOAD, "\"organization_id\":\"" + ORGANIZATION + "\"")))
                .orElseThrow();

        assertThat(event.requestId()).isEqualTo(REQUEST);
        assertThat(event.courseCohortId()).isEqualTo(COHORT);
        assertThat(event.challengeId()).isEqualTo(CHALLENGE);
        assertThat(event.organizationId()).isEqualTo(ORGANIZATION);
        assertThat(event.eventId()).isEqualTo(EVENT);
        assertThat(event.status()).isEqualTo("READY");
        assertThat(event.failureCode()).isNull();
    }

    @Test
    void parsesAFailedEventWithItsSafeCode() {
        var event = parser.parse(record("AUTHORING_CHANGESET_FAILED", REQUEST.toString(),
                envelope("AUTHORING_CHANGESET_FAILED", FAILED_PAYLOAD,
                        "\"organization_id\":\"" + ORGANIZATION + "\""))).orElseThrow();

        assertThat(event.status()).isEqualTo("FAILED");
        assertThat(event.failureCode()).isEqualTo("model_error");
    }

    @Test
    void ignoresEventTypesItDoesNotOwn() {
        assertThat(parser.parse(record("SCORE_CALCULATED", REQUEST.toString(),
                envelope("SCORE_CALCULATED", READY_PAYLOAD, "\"organization_id\":\"" + ORGANIZATION + "\"")))).isEmpty();
    }

    @Test
    void rejectsAnEnvelopeWithoutOrganization() {
        assertInvalid(record("AUTHORING_CHANGESET_READY", REQUEST.toString(),
                envelope("AUTHORING_CHANGESET_READY", READY_PAYLOAD, null)), "organization_id");
    }

    @Test
    void rejectsAnOrganizationHeaderThatDiffersFromTheEnvelope() {
        var body = envelope("AUTHORING_CHANGESET_READY", READY_PAYLOAD, "\"organization_id\":\"" + ORGANIZATION + "\"");
        assertInvalid(new AuthoringStatusRecord(REQUEST.toString(), EVENT.toString(), "AUTHORING_CHANGESET_READY",
                TRACEPARENT, "req-1", UUID.randomUUID().toString(), body), "organization_id header");
        assertInvalid(new AuthoringStatusRecord(REQUEST.toString(), EVENT.toString(), "AUTHORING_CHANGESET_READY",
                TRACEPARENT, "req-1", null, body), "organization_id header");
    }

    @Test
    void rejectsAKeyThatDiffersFromThePayloadRequest() {
        assertInvalid(record("AUTHORING_CHANGESET_READY", UUID.randomUUID().toString(),
                envelope("AUTHORING_CHANGESET_READY", READY_PAYLOAD,
                        "\"organization_id\":\"" + ORGANIZATION + "\"")), "Kafka key");
    }

    @Test
    void rejectsAStatusThatContradictsTheType() {
        assertInvalid(record("AUTHORING_CHANGESET_FAILED", REQUEST.toString(),
                envelope("AUTHORING_CHANGESET_FAILED", READY_PAYLOAD,
                        "\"organization_id\":\"" + ORGANIZATION + "\"")), "status");
    }

    @Test
    void rejectsAnUnsafeFailureCode() {
        String unsafe = FAILED_PAYLOAD.replace("model_error", "boom: secret detail");
        assertInvalid(record("AUTHORING_CHANGESET_FAILED", REQUEST.toString(),
                envelope("AUTHORING_CHANGESET_FAILED", unsafe, "\"organization_id\":\"" + ORGANIZATION + "\"")),
                "failure_code");
    }

    @Test
    void rejectsBrokenEnvelopeAndMetadata() {
        String org = "\"organization_id\":\"" + ORGANIZATION + "\"";
        String good = envelope("AUTHORING_CHANGESET_READY", READY_PAYLOAD, org);
        assertInvalid(record("AUTHORING_CHANGESET_READY", REQUEST.toString(), good.replace("\"event_version\":1",
                "\"event_version\":2")), "event_version");
        assertInvalid(record("AUTHORING_CHANGESET_READY", REQUEST.toString(),
                good.replace("tema-07-llm-service", "tema-99-other")), "producer");
        assertInvalid(record("AUTHORING_CHANGESET_READY", REQUEST.toString(),
                good.replace("2026-10-29T12:00:00Z", "2026-10-29T12:00:00-03:00")), "timestamp");
        assertInvalid(record("AUTHORING_CHANGESET_READY", REQUEST.toString(),
                good.replace(EVENT.toString(), UUID.randomUUID().toString())), "eventId header");
        assertInvalid(new AuthoringStatusRecord(REQUEST.toString(), EVENT.toString(), "AUTHORING_CHANGESET_FAILED",
                TRACEPARENT, "req-1", ORGANIZATION.toString(), good), "eventType header");
        assertInvalid(new AuthoringStatusRecord(REQUEST.toString(), EVENT.toString(), "AUTHORING_CHANGESET_READY",
                null, "req-1", ORGANIZATION.toString(), good), "traceparent");
        assertInvalid(new AuthoringStatusRecord(REQUEST.toString(), EVENT.toString(), "AUTHORING_CHANGESET_READY",
                TRACEPARENT, " ", ORGANIZATION.toString(), good), "X-Request-Id");
        assertInvalid(record("AUTHORING_CHANGESET_READY", REQUEST.toString(), "not json"), "valid JSON");
        assertInvalid(record("AUTHORING_CHANGESET_READY", REQUEST.toString(), "[]"), "JSON object");
        assertInvalid(record("AUTHORING_CHANGESET_READY", REQUEST.toString(),
                good.replace(READY_PAYLOAD, "\"x\"")), "payload");
    }

    private void assertInvalid(AuthoringStatusRecord record, String reason) {
        assertThatThrownBy(() -> parser.parse(record)).isInstanceOf(InvalidLlmEventException.class)
                .hasMessageContaining(reason);
    }

    private static AuthoringStatusRecord record(String type, String key, String body) {
        return new AuthoringStatusRecord(key, EVENT.toString(), type, TRACEPARENT, "req-1",
                ORGANIZATION.toString(), body);
    }

    private static String envelope(String type, String payload, String organization) {
        return "{\"event_id\":\"" + EVENT + "\",\"event_type\":\"" + type + "\",\"event_version\":1,"
                + "\"timestamp\":\"2026-10-29T12:00:00Z\",\"producer\":\"tema-07-llm-service\","
                + "\"payload\":" + payload + (organization == null ? "" : "," + organization) + "}";
    }
}
