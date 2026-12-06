package ar.edu.utn.frc.tup.p4.llm.grading;

import ar.edu.utn.frc.tup.p4.llm.score.InvalidLlmEventException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingInferenceStatusEventParserTest {
    private static final UUID EVENT = UUID.randomUUID();
    private static final UUID INFERENCE = UUID.randomUUID();
    private static final String CALLER = "practical-challenge-service";
    private final GradingInferenceStatusEventParser parser =
            new GradingInferenceStatusEventParser(new ObjectMapper(), CALLER);

    private static String event(String type, String payload) {
        return "{\"event_id\":\"" + EVENT + "\",\"event_type\":\"" + type + "\",\"event_version\":1,"
                + "\"timestamp\":\"2026-11-13T12:00:00Z\",\"producer\":\"tema-07-llm-service\","
                + "\"organization_id\":\"" + UUID.randomUUID() + "\",\"payload\":" + payload + "}";
    }

    private static String payload(String caller, String status, String extra) {
        return "{\"inference_id\":\"" + INFERENCE + "\",\"course_cohort_id\":\"" + UUID.randomUUID()
                + "\",\"caller_service\":\"" + caller + "\",\"status\":\"" + status + "\"" + extra + "}";
    }

    @Test
    void readsACompletedInferenceWithItsAttemptReference() {
        var parsed = parser.parse(INFERENCE.toString(), event("INFERENCE_COMPLETED",
                payload(CALLER, "COMPLETED", ",\"external_reference\":\"attempt-1\"")));

        assertThat(parsed).contains(new GradingInferenceStatusEvent(EVENT, INFERENCE, "COMPLETED", "attempt-1"));
    }

    @Test
    void readsAFailedInferenceWithoutAReference() {
        var parsed = parser.parse(INFERENCE.toString(), event("INFERENCE_FAILED",
                payload(CALLER, "FAILED", ",\"failure_code\":\"PROVIDER_ERROR\"")));

        assertThat(parsed).contains(new GradingInferenceStatusEvent(EVENT, INFERENCE, "FAILED", null));
    }

    @Test
    void ignoresOtherEventTypesAndInferencesOfAnotherCaller() {
        assertThat(parser.parse("k", event("SCORE_CALCULATED", "{}"))).isEmpty();
        assertThat(parser.parse("k", event("INFERENCE_STARTED", "{}"))).isEmpty();
        assertThat(parser.parse(INFERENCE.toString(), event("INFERENCE_CANCELLED",
                payload("another-service", "CANCELLED", "")))).isEmpty();
    }

    @Test
    void rejectsABrokenOwnedEvent() {
        String id = INFERENCE.toString();
        assertThatThrownBy(() -> parser.parse(id, "not json")).isInstanceOf(InvalidLlmEventException.class);
        assertThatThrownBy(() -> parser.parse(id, "[]")).isInstanceOf(InvalidLlmEventException.class);
        assertThatThrownBy(() -> parser.parse(id, event("INFERENCE_COMPLETED", "\"text\"")))
                .isInstanceOf(InvalidLlmEventException.class).hasMessageContaining("payload");
        assertThatThrownBy(() -> parser.parse("another-key", event("INFERENCE_COMPLETED",
                payload(CALLER, "COMPLETED", "")))).hasMessageContaining("Kafka key");
        assertThatThrownBy(() -> parser.parse(id, event("INFERENCE_COMPLETED", payload(CALLER, "FAILED", ""))))
                .hasMessageContaining("payload.status");
        assertThatThrownBy(() -> parser.parse(id, event("INFERENCE_COMPLETED", payload(CALLER, "COMPLETED", ""))
                .replace("\"event_version\":1", "\"event_version\":2"))).hasMessageContaining("event_version");
        assertThatThrownBy(() -> parser.parse(id, event("INFERENCE_COMPLETED", payload(CALLER, "COMPLETED", ""))
                .replace("tema-07-llm-service", "someone-else"))).hasMessageContaining("producer");
    }
}
