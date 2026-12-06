package com.utn.socialnotifications.notifications.calibration.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.notifications.calibration.service.CalibrationOutcomeNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class CalibrationOutcomeNotificationListenerTest {

    private static final String SOBRE_APROBADA = """
            {"event_id":"6f1c2d3e-4a5b-4c6d-8e7f-9a0b1c2d3e4f","event_type":"CALIBRATION_APPROVED",
             "event_version":1,"timestamp":"2026-11-16T10:00:00Z","producer":"tema-07-llm-service",
             "organization_id":"11111111-2222-4333-8444-555555555555",
             "payload":{"calibration_run_id":"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
               "course_id":"99999999-8888-4777-8666-555555555555",
               "deviation_metric":4.2,"dimension_deviations":{"claridad":3.1},
               "occurred_at":"2026-11-16T10:00:00Z"}}
            """;

    private CalibrationOutcomeNotificationService service;
    private Acknowledgment acknowledgment;
    private CalibrationOutcomeNotificationListener listener;

    @BeforeEach
    void setUp() {
        // La aplicación usa SNAKE_CASE (spring.jackson.property-naming-strategy): el sobre llega como event_type.
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        service = mock(CalibrationOutcomeNotificationService.class);
        acknowledgment = mock(Acknowledgment.class);
        listener = new CalibrationOutcomeNotificationListener(mapper, service);
    }

    @Test
    void sobreValidoSeEntregaAlServicioYSeConfirma() {
        listener.onLlmEvent(SOBRE_APROBADA, acknowledgment);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(service).handle(captor.capture());
        EventEnvelope<?> envelope = captor.getValue();
        assertEquals("CALIBRATION_APPROVED", envelope.eventType());
        assertEquals(1, envelope.eventVersion());
        assertEquals("11111111-2222-4333-8444-555555555555", envelope.organizationId().toString());
        assertNotNull(envelope.payload());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void mensajeQueNoEsUnSobreSeDescartaYSeConfirma() {
        listener.onLlmEvent("{no es json", acknowledgment);

        verifyNoInteractions(service);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void mensajeVacioSeDescartaYSeConfirma() {
        listener.onLlmEvent("", acknowledgment);

        verify(service, never()).handle(any());
        verify(acknowledgment).acknowledge();
    }
}
