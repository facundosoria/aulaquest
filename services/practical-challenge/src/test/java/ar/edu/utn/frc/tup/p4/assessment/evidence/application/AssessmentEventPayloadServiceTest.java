package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceEventNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** TML-022 and CON-008: the payload route returns the typed payload or the erasure marker. */
class AssessmentEventPayloadServiceTest {

    private static final UUID ATTEMPT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID EVENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID ERASURE_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    private final AssessmentEventReadRepository events = mock(AssessmentEventReadRepository.class);
    private final AssessmentEventPayloadService service = new AssessmentEventPayloadService(events,
            JsonMapper.builder().build());

    @Test
    void returnsTheTypedPayloadOfTheAttemptsEvent() {
        when(events.findPayloadByEvent(ATTEMPT_ID.toString(), EVENT_ID))
                .thenReturn(Optional.of("{\"intervalSec\":20,\"bufferedEvents\":0}"));

        JsonNode payload = service.payload(ATTEMPT_ID, EVENT_ID);

        assertThat(payload.get("intervalSec").asInt()).isEqualTo(20);
        assertThat(payload.get("bufferedEvents").asInt()).isZero();
    }

    @Test
    void returnsTheErasureMarkerVerbatim() {
        when(events.findPayloadByEvent(ATTEMPT_ID.toString(), EVENT_ID)).thenReturn(Optional.of(
                "{\"erased\":true,\"erasureEventId\":\"" + ERASURE_ID + "\"}"));

        JsonNode payload = service.payload(ATTEMPT_ID, EVENT_ID);

        assertThat(payload.path("erased").asBoolean(false)).isTrue();
        assertThat(payload.path("erasureEventId").asString()).isEqualTo(ERASURE_ID.toString());
        when(events.findErasureAuditByEvent(ATTEMPT_ID.toString(), EVENT_ID)).thenReturn(Optional.of(ERASURE_ID));
        assertThat(service.erasureAuditId(ATTEMPT_ID, EVENT_ID)).contains(ERASURE_ID);
    }

    @Test
    void refusesAnEventThatIsNotPartOfTheAttempt() {
        when(events.findPayloadByEvent(ATTEMPT_ID.toString(), EVENT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.payload(ATTEMPT_ID, EVENT_ID))
                .isInstanceOf(EvidenceEventNotFoundException.class)
                .hasMessageContaining(EVENT_ID.toString());
    }

    @Test
    void failsWhenTheStoredPayloadIsNotValidJson() {
        when(events.findPayloadByEvent(ATTEMPT_ID.toString(), EVENT_ID)).thenReturn(Optional.of("not-json"));

        assertThatThrownBy(() -> service.payload(ATTEMPT_ID, EVENT_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(EVENT_ID.toString());
    }
}
