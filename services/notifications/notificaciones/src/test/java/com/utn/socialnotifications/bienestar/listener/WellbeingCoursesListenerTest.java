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
import com.utn.socialnotifications.bienestar.service.WellbeingLivesMaxRefreshService;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class WellbeingCoursesListenerTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION = Organizations.ORG_A;
    private static final Instant EVENT_TIME = Instant.parse("2026-10-19T10:00:00Z");

    private WellbeingSignalService signalService;
    private WellbeingProcessedEventRepository processedEventRepository;
    private WellbeingLivesMaxRefreshService livesMaxRefreshService;
    private Acknowledgment acknowledgment;
    private WellbeingCoursesListener listener;

    @BeforeEach
    void setUp() {
        signalService = mock(WellbeingSignalService.class);
        processedEventRepository = mock(WellbeingProcessedEventRepository.class);
        livesMaxRefreshService = mock(WellbeingLivesMaxRefreshService.class);
        acknowledgment = mock(Acknowledgment.class);
        listener = new WellbeingCoursesListener(new ContractEventReader(new ObjectMapper()), signalService,
                processedEventRepository, livesMaxRefreshService,
                Clock.fixed(EVENT_TIME.plusSeconds(1), ZoneOffset.UTC));
    }

    @Test
    void anEnrollmentOpensTheRow() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onCourseEvent(event("STUDENT_ENROLLED", studentAndCourse()), acknowledgment);

        verify(signalService).enroll(STUDENT, COURSE, EVENT_TIME);
        verify(processedEventRepository).save(any(WellbeingProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aBajaClosesTheRow() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onCourseEvent(event("STUDENT_UNENROLLED", studentAndCourse()), acknowledgment);

        verify(signalService).deactivate(STUDENT, COURSE, EVENT_TIME);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void archivingTheCourseClosesEveryRow() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onCourseEvent(event("COURSE_COHORT_ARCHIVED", "{\"course_cohort_id\":\"" + COURSE + "\"}"),
                acknowledgment);

        verify(signalService).deactivateCourse(COURSE, EVENT_TIME);
        verify(signalService, never()).deactivate(any(), any(), any());
    }

    @Test
    void ignoresEventsThatDoNotChangeMembership() {
        listener.onCourseEvent(event("PROFESSOR_ASSIGNED", studentAndCourse()), acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aPar12OverrideRefreshesTheLivesCeilingOfTheCourse() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onCourseEvent(event("COURSE_PARAMETERS_CHANGED",
                "{\"course_cohort_id\":\"" + COURSE + "\",\"changed_keys\":[\"PAR-12\"]}"),
                acknowledgment);

        verify(livesMaxRefreshService).refreshCourse(COURSE, ORGANIZATION);
        verify(processedEventRepository).save(any(WellbeingProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anotherCourseParameterDoesNotRefreshTheLivesCeiling() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onCourseEvent(event("COURSE_PARAMETERS_CHANGED",
                "{\"course_cohort_id\":\"" + COURSE + "\",\"changed_keys\":[\"PAR-09\"]}"),
                acknowledgment);

        verify(livesMaxRefreshService, never()).refreshCourse(any(), any());
        verify(processedEventRepository).save(any(WellbeingProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void duplicateEventIsIgnoredCleanly() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(true);

        listener.onCourseEvent(event("STUDENT_ENROLLED", studentAndCourse()), acknowledgment);

        verifyNoInteractions(signalService);
        verify(processedEventRepository, never()).save(any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anEnrollmentWithoutTheStudentCannotBeUnderstood() {
        String payload = event("STUDENT_ENROLLED", "{\"course_id\":\"" + COURSE + "\"}");

        assertThrows(CorruptWellbeingEventException.class, () -> listener.onCourseEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    private static String studentAndCourse() {
        return "{\"student_id\":\"" + STUDENT + "\",\"course_cohort_id\":\"" + COURSE + "\"}";
    }

    private static String event(final String type, final String payloadJson) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"" + type + "\","
                + "\"event_version\":1,\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-02-cursos\",\"organization_id\":\"" + ORGANIZATION + "\","
                + "\"payload\":" + payloadJson + "}";
    }
}
