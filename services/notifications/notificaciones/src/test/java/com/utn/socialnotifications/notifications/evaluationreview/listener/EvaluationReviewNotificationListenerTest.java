package com.utn.socialnotifications.notifications.evaluationreview.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.notifications.evaluationreview.service.EvaluationReviewNotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.support.Acknowledgment;

class EvaluationReviewNotificationListenerTest {

    private static final String SOBRE = """
            {"event_id":"6f1c2d3e-4a5b-4c6d-8e7f-9a0b1c2d3e4f","event_type":"SCORE_UNDER_REVIEW",
             "event_version":1,"timestamp":"2026-11-18T10:00:00Z","producer":"tema-07-llm-service",
             "organization_id":"11111111-2222-4333-8444-555555555555",
             "payload":{"attempt_id":"aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee",
               "course_cohort_id":"99999999-8888-4777-8666-555555555555",
               "learner_id":"12345678-1234-4234-8234-123456789012",
               "review_due_at":"2026-11-19T06:00:00Z"}}
            """;

    private EvaluationReviewNotificationService service;
    private Acknowledgment acknowledgment;
    private EvaluationReviewNotificationListener listener;

    @BeforeEach
    void setUp() {
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        service = mock(EvaluationReviewNotificationService.class);
        acknowledgment = mock(Acknowledgment.class);
        listener = new EvaluationReviewNotificationListener(mapper, service);
    }

    @Test
    void sobreValidoSeEntregaAlServicioYSeConfirma() {
        listener.onLlmEvent(SOBRE, acknowledgment);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(service).handle(captor.capture());
        assertEquals("SCORE_UNDER_REVIEW", captor.getValue().eventType());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void jsonIlegibleSeDescartaConfirmandoSinLlamarAlServicio() {
        listener.onLlmEvent("no es json", acknowledgment);

        verify(service, never()).handle(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void siElServicioFallaNoSeConfirmaParaQueSeReintente() {
        org.mockito.Mockito.doThrow(new IllegalStateException("boom")).when(service).handle(any());

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> listener.onLlmEvent(SOBRE, acknowledgment));

        verify(acknowledgment, never()).acknowledge();
    }
}
