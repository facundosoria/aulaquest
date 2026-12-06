package com.utn.socialnotifications.bienestar.listener;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class WellbeingChallengesListenerTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final Instant EVENT_TIME = Instant.parse("2026-10-14T10:00:00Z");

    private WellbeingSignalService signalService;
    private WellbeingProcessedEventRepository processedEventRepository;
    private Acknowledgment acknowledgment;
    private WellbeingChallengesListener listener;

    @BeforeEach
    void setUp() {
        signalService = mock(WellbeingSignalService.class);
        processedEventRepository = mock(WellbeingProcessedEventRepository.class);
        acknowledgment = mock(Acknowledgment.class);
        listener = new WellbeingChallengesListener(new ContractEventReader(new ObjectMapper()),
                signalService, processedEventRepository,
                Clock.fixed(EVENT_TIME.plusSeconds(1), ZoneOffset.UTC));
    }

    @Test
    void ingestsACompletionOnce() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onChallengeEvent(completion("ch-1"), acknowledgment);

        verify(signalService).recordChallengeActivity(STUDENT, "ch-1", EVENT_TIME, null);
        verify(processedEventRepository).save(any(WellbeingProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void passesTheCourseWhenTheEventCarriesOne() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);
        UUID course = UUID.randomUUID();

        listener.onChallengeEvent(event("CHALLENGE_COMPLETED",
                "{\"id_user\":\"" + STUDENT + "\",\"challenge_id\":\"ch-1\",\"course_id\":\"" + course + "\"}"),
                acknowledgment);

        verify(signalService).recordChallengeActivity(STUDENT, "ch-1", EVENT_TIME, course);
    }

    @Test
    void passesTheCourseCarriedAsIdCourseByTheChallengesEngine() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);
        UUID course = UUID.randomUUID();

        listener.onChallengeEvent(event("CHALLENGE_COMPLETED",
                "{\"id_user\":\"" + STUDENT + "\",\"challenge_id\":\"ch-1\",\"id_course\":\"" + course + "\"}"),
                acknowledgment);

        verify(signalService).recordChallengeActivity(STUDENT, "ch-1", EVENT_TIME, course);
    }

    @Test
    void aDuplicateIsAcknowledgedWithoutTouchingTheSignals() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(true);

        listener.onChallengeEvent(completion("ch-1"), acknowledgment);

        verify(signalService, never()).recordChallengeActivity(any(), anyString(), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresOtherChallengeTypes() {
        listener.onChallengeEvent(event("CHALLENGE_PUBLISHED", "{\"id_user\":\"" + STUDENT + "\"}"),
                acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void discardsUnsupportedVersions() {
        String payload = "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"CHALLENGE_COMPLETED\","
                + "\"event_version\":2,\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-03-challenges-service\",\"payload\":{}}";

        listener.onChallengeEvent(payload, acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aCompletionWithoutTheStudentCannotBeUnderstood() {
        String payload = "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"CHALLENGE_COMPLETED\","
                + "\"event_version\":1,\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-03-challenges-service\",\"payload\":{\"challenge_id\":\"ch-1\"}}";

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onChallengeEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    @Test
    void aRecordWithoutEventIdCannotBeUnderstood() {
        String payload = "{\"event_type\":\"CHALLENGE_COMPLETED\",\"event_version\":1,"
                + "\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-03-challenges-service\",\"payload\":{\"id_user\":\""
                + STUDENT + "\",\"challenge_id\":\"ch-1\"}}";

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onChallengeEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    private static String completion(final String challengeId) {
        return event("CHALLENGE_COMPLETED",
                "{\"id_user\":\"" + STUDENT + "\",\"challenge_id\":\"" + challengeId + "\"}");
    }

    private static String event(final String type, final String payloadJson) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"" + type + "\","
                + "\"event_version\":1,\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-03-challenges-service\",\"payload\":" + payloadJson + "}";
    }
}
