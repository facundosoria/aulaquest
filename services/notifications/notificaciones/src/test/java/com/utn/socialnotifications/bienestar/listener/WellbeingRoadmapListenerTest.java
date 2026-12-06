package com.utn.socialnotifications.bienestar.listener;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.exception.CorruptWellbeingEventException;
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

class WellbeingRoadmapListenerTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final Instant EVENT_TIME = Instant.parse("2026-10-17T12:00:00Z");

    private WellbeingSignalService signalService;
    private WellbeingProcessedEventRepository processedEventRepository;
    private Acknowledgment acknowledgment;
    private WellbeingRoadmapListener listener;

    @BeforeEach
    void setUp() {
        signalService = mock(WellbeingSignalService.class);
        processedEventRepository = mock(WellbeingProcessedEventRepository.class);
        acknowledgment = mock(Acknowledgment.class);
        listener = new WellbeingRoadmapListener(new ContractEventReader(new ObjectMapper()),
                signalService, processedEventRepository,
                Clock.fixed(EVENT_TIME.plusSeconds(1), ZoneOffset.UTC));
    }

    @Test
    void ingestsTheAvailabilityCountersOnce() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onRoadmapEvent(availability(), acknowledgment);

        verify(signalService).recordProgress(STUDENT, COURSE, 7, 10, 3, EVENT_TIME);
        verify(processedEventRepository).save(any(WellbeingProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aDuplicateIsAcknowledgedWithoutTouchingTheSignals() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(true);

        listener.onRoadmapEvent(availability(), acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresOtherRoadmapEvents() {
        listener.onRoadmapEvent(event("NODE_COMPLETED", "{}"), acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void discardsUnsupportedVersions() {
        listener.onRoadmapEvent(eventWithVersion(2), acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aMissingStudentCannotBeUnderstood() {
        String payload = event("ROADMAP_MANDATORY_AVAILABILITY_CHANGED",
                "{\"course_cohort_id\":\"" + COURSE + "\",\"mandatory_completed_count\":7,"
                        + "\"mandatory_available_count\":10,\"optional_available_count\":3}");

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onRoadmapEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    @Test
    void aMissingCourseCannotBeUnderstood() {
        String payload = event("ROADMAP_MANDATORY_AVAILABILITY_CHANGED",
                "{\"student_id\":\"" + STUDENT + "\",\"mandatory_completed_count\":7,"
                        + "\"mandatory_available_count\":10,\"optional_available_count\":3}");

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onRoadmapEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    @Test
    void aMissingCounterCannotBeUnderstood() {
        String payload = event("ROADMAP_MANDATORY_AVAILABILITY_CHANGED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_cohort_id\":\"" + COURSE + "\","
                        + "\"mandatory_available_count\":10,\"optional_available_count\":3}");

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onRoadmapEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    @Test
    void fallsBackToTheEnvelopeWhenThePayloadHasNoOccurredAt() {
        String payload = event("ROADMAP_MANDATORY_AVAILABILITY_CHANGED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_cohort_id\":\"" + COURSE + "\","
                        + "\"mandatory_completed_count\":7,\"mandatory_available_count\":10,"
                        + "\"optional_available_count\":3}");

        listener.onRoadmapEvent(payload, acknowledgment);

        verify(signalService).recordProgress(STUDENT, COURSE, 7, 10, 3, EVENT_TIME);
    }

    @Test
    void aRecordWithoutEventIdCannotBeUnderstood() {
        String payload = "{\"event_type\":\"ROADMAP_MANDATORY_AVAILABILITY_CHANGED\","
                + "\"event_version\":1,\"timestamp\":\"" + EVENT_TIME + "\",\"payload\":{}}";

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onRoadmapEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    private static String availability() {
        return event("ROADMAP_MANDATORY_AVAILABILITY_CHANGED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_cohort_id\":\"" + COURSE + "\","
                        + "\"mandatory_completed_count\":7,\"mandatory_available_count\":10,"
                        + "\"optional_available_count\":3,\"occurred_at\":\"" + EVENT_TIME + "\"}");
    }

    private static String eventWithVersion(final int version) {
        return "{\"event_id\":\"" + EVENT_ID + "\","
                + "\"event_type\":\"ROADMAP_MANDATORY_AVAILABILITY_CHANGED\","
                + "\"event_version\":" + version + ",\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-10-roadmap-service\",\"payload\":{}}";
    }

    private static String event(final String type, final String payloadJson) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"" + type + "\","
                + "\"event_version\":1,\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-10-roadmap-service\",\"payload\":" + payloadJson + "}";
    }
}
