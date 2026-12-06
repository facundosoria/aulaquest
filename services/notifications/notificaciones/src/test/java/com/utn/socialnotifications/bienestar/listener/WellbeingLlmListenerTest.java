package com.utn.socialnotifications.bienestar.listener;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.exception.CorruptWellbeingEventException;
import com.utn.socialnotifications.bienestar.model.AiScoreStatus;
import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class WellbeingLlmListenerTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final String ATTEMPT = UUID.randomUUID().toString();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final Instant EVENT_TIME = Instant.parse("2026-10-14T10:00:00Z");

    private WellbeingSignalService signalService;
    private WellbeingProcessedEventRepository processedEventRepository;
    private Acknowledgment acknowledgment;
    private WellbeingLlmListener listener;

    @BeforeEach
    void setUp() {
        signalService = mock(WellbeingSignalService.class);
        processedEventRepository = mock(WellbeingProcessedEventRepository.class);
        acknowledgment = mock(Acknowledgment.class);
        listener = new WellbeingLlmListener(new ContractEventReader(new ObjectMapper()), signalService,
                processedEventRepository, Clock.fixed(EVENT_TIME.plusSeconds(1), ZoneOffset.UTC));
    }

    @Test
    void ingestsAnIssuedScoreWithTheRealContract() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onLlmEvent(calculated(85), acknowledgment);

        verify(signalService).recordAiScore(STUDENT, COURSE, ATTEMPT, 85, AiScoreStatus.EMITTED,
                EVENT_TIME);
        verify(processedEventRepository).save(any(WellbeingProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ingestsADeferralAsPending() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onLlmEvent(event("SCORE_DEFERRED",
            "{\"attempt_id\":\"" + ATTEMPT + "\",\"course_cohort_id\":\"" + COURSE
                + "\",\"learner_id\":\"" + STUDENT + "\",\"reason\":\"MODEL_UNAVAILABLE\"}"),
            acknowledgment);

        verify(signalService).recordAiScore(STUDENT, COURSE, ATTEMPT, null, AiScoreStatus.PENDING,
                EVENT_TIME);
    }

    @Test
    void ingestsANotEvaluatedOutcomeAsExcluded() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onLlmEvent(event("SCORE_NOT_EVALUATED",
            "{\"attempt_id\":\"" + ATTEMPT + "\",\"course_cohort_id\":\"" + COURSE
                + "\",\"learner_id\":\"" + STUDENT + "\",\"reason\":\"NO_CHAT\"}"),
            acknowledgment);

        verify(signalService).recordAiScore(STUDENT, COURSE, ATTEMPT, null,
                AiScoreStatus.NOT_EVALUATED, EVENT_TIME);
    }

    @Test
    void ingestsExhaustedRetriesAsExcluded() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onLlmEvent(event("SCORE_DEFERRED_RETRY_EXHAUSTED",
            "{\"attempt_id\":\"" + ATTEMPT + "\",\"course_cohort_id\":\"" + COURSE
                + "\",\"learner_id\":\"" + STUDENT + "\",\"attempt_count\":5,"
                + "\"occurred_at\":\"2026-10-14T10:00:00Z\"}"),
            acknowledgment);

        verify(signalService).recordAiScore(STUDENT, COURSE, ATTEMPT, null,
                AiScoreStatus.NOT_EVALUATED, EVENT_TIME);
    }

    @Test
    void ingestsACorrectionAsModified() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onLlmEvent(event("SCORE_CORRECTED",
            "{\"attempt_id\":\"" + ATTEMPT + "\",\"course_cohort_id\":\"" + COURSE
                + "\",\"learner_id\":\"" + STUDENT + "\",\"correction_id\":\"c-1\","
                + "\"previous_score\":60,\"score\":85,\"origin\":\"APPEAL\"}"),
            acknowledgment);

        verify(signalService).recordAiScore(STUDENT, COURSE, ATTEMPT, 85, AiScoreStatus.MODIFIED,
                EVENT_TIME);
    }

    @Test
    void aDuplicateIsAcknowledgedWithoutTouchingTheSignals() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(true);

        listener.onLlmEvent(calculated(85), acknowledgment);

        verify(signalService, never()).recordAiScore(any(), any(), anyString(), any(), any(), any());
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresOtherLlmTypes() {
        listener.onLlmEvent(event("MESSAGE_UNBLOCKED", "{}"), acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anEvaluationWithoutAttemptCannotBeUnderstood() {
        String payload = event("SCORE_CALCULATED",
                "{\"course_cohort_id\":\"" + COURSE + "\",\"learner_id\":\"" + STUDENT
                        + "\",\"score\":85}");

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onLlmEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    @Test
    void anIssuedScoreWithoutTheScoreCannotBeUnderstood() {
        String payload = event("SCORE_CALCULATED",
                "{\"attempt_id\":\"" + ATTEMPT + "\",\"course_cohort_id\":\"" + COURSE
                        + "\",\"learner_id\":\"" + STUDENT + "\"}");

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onLlmEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    private static String calculated(final int score) {
        return event("SCORE_CALCULATED",
                "{\"attempt_id\":\"" + ATTEMPT + "\",\"course_cohort_id\":\"" + COURSE
                        + "\",\"learner_id\":\"" + STUDENT + "\",\"rubric_version_id\":\"r-1\","
                        + "\"rubric_kind\":\"DEFAULT_INSTITUTIONAL\",\"score\":" + score + ","
                        + "\"dimensions\":{\"autonomy\":80,\"clarity\":90},"
                        + "\"evaluator\":{\"provider\":\"p\",\"model\":\"m\"}}");
    }

    private static String event(final String type, final String payloadJson) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"" + type + "\","
                + "\"event_version\":1,\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-07-llm-service\",\"payload\":" + payloadJson + "}";
    }
}
