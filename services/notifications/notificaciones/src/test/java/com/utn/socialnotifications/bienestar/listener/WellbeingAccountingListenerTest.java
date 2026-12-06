package com.utn.socialnotifications.bienestar.listener;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.exception.CorruptWellbeingEventException;
import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import com.utn.socialnotifications.bienestar.repository.WellbeingProcessedEventRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingLivesLimitService;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.shared.kafka.ContractEventReader;
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class WellbeingAccountingListenerTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final UUID ORGANIZATION = Organizations.ORG_A;
    private static final Instant EVENT_TIME = Instant.parse("2026-10-18T21:40:05Z");

    private WellbeingSignalService signalService;
    private WellbeingProcessedEventRepository processedEventRepository;
    private WellbeingLivesLimitService livesLimitService;
    private Acknowledgment acknowledgment;
    private WellbeingAccountingListener listener;

    @BeforeEach
    void setUp() {
        signalService = mock(WellbeingSignalService.class);
        processedEventRepository = mock(WellbeingProcessedEventRepository.class);
        livesLimitService = mock(WellbeingLivesLimitService.class);
        acknowledgment = mock(Acknowledgment.class);
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.of(5));
        listener = new WellbeingAccountingListener(new ContractEventReader(new ObjectMapper()),
                signalService, processedEventRepository, livesLimitService,
                Clock.fixed(EVENT_TIME.plusSeconds(1), ZoneOffset.UTC));
    }

    @Test
    void ingestsADebitedLifeWithTheResultingBalance() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("LIFE_DEBITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"quantity\":1,\"current_lives\":0,\"never_lost_a_life\":false}"),
                acknowledgment);

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 0, 5, false, EVENT_TIME);
        verify(processedEventRepository).save(any(WellbeingProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ingestsACreditedLife() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("LIFE_CREDITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_cohort_id\":\"" + COURSE + "\","
                        + "\"current_lives\":4,\"never_lost_a_life\":true}"),
                acknowledgment);

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 4, 5, true, EVENT_TIME);
    }

    @Test
    void ingestsALifeMovementReversedWithResultingBalanceAndRestoredNeverLostFlag() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("LIFE_MOVEMENT_REVERSED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"quantity\":1,\"current_lives\":3,\"never_lost_a_life\":true,"
                        + "\"movement_type\":\"LIFE_REVERSAL\",\"reversion_of_id\":\""
                        + UUID.randomUUID() + "\"}"),
                acknowledgment);

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 3, 5, true, EVENT_TIME);
        verify(processedEventRepository).save(any(WellbeingProcessedEvent.class));
        verify(acknowledgment).acknowledge();
    }

    @Test
    void keepsTheCourseCeilingEvenWhenTheCurrentBalanceExceedsIt() {
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.of(3));
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("LIFE_CREDITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"current_lives\":4,\"never_lost_a_life\":true}"),
                acknowledgment);

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 4, 3, true, EVENT_TIME);
    }

    @Test
    void recordsTheBalanceWhenCoursesCannotAnswerTheCeiling() {
        when(livesLimitService.maxLives(COURSE, ORGANIZATION)).thenReturn(Optional.empty());
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("LIFE_DEBITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"current_lives\":2}"),
                acknowledgment);

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 2, null, null, EVENT_TIME);
    }

    @Test
    void aDuplicateIsAcknowledgedWithoutTouchingTheSignals() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(true);

        listener.onAccountingEvent(event("LIFE_DEBITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"current_lives\":2}"),
                acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresOtherAccountingEvents() {
        listener.onAccountingEvent(event("BALANCE_CREDITED", "{}"), acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void discardsUnsupportedVersions() {
        String payload = "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"LIFE_DEBITED\","
                + "\"event_version\":2,\"timestamp\":\"" + EVENT_TIME + "\",\"payload\":{}}";

        listener.onAccountingEvent(payload, acknowledgment);

        verifyNoInteractions(signalService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aMissingStudentCannotBeUnderstood() {
        String payload = event("LIFE_DEBITED",
                "{\"course_id\":\"" + COURSE + "\",\"current_lives\":2}");

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onAccountingEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    @Test
    void aMissingBalanceCannotBeUnderstood() {
        String payload = event("LIFE_DEBITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\"}");

        assertThrows(CorruptWellbeingEventException.class,
                () -> listener.onAccountingEvent(payload, acknowledgment));
        verifyNoInteractions(signalService);
    }

    @Test
    void toleratesAMissingNeverLostFlag() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);

        listener.onAccountingEvent(event("LIFE_DEBITED",
                "{\"student_id\":\"" + STUDENT + "\",\"course_id\":\"" + COURSE + "\","
                        + "\"current_lives\":2}"),
                acknowledgment);

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 2, 5, null, EVENT_TIME);
    }

    @Test
    void usesTheClockWhenTheEnvelopeHasNoTimestamp() {
        when(processedEventRepository.existsById(EVENT_ID)).thenReturn(false);
        String payload = "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"LIFE_DEBITED\","
                + "\"event_version\":1,\"organization_id\":\"" + ORGANIZATION + "\","
                + "\"payload\":{\"student_id\":\"" + STUDENT + "\","
                + "\"course_id\":\"" + COURSE + "\",\"current_lives\":2}}";

        listener.onAccountingEvent(payload, acknowledgment);

        verify(signalService).recordLivesSignal(STUDENT, COURSE, 2, 5, null,
                EVENT_TIME.plusSeconds(1));
    }

    private static String event(final String type, final String payloadJson) {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"" + type + "\","
                + "\"event_version\":1,\"timestamp\":\"" + EVENT_TIME + "\","
                + "\"producer\":\"tema-08-accounting-service\",\"organization_id\":\"" + ORGANIZATION + "\","
                + "\"payload\":" + payloadJson + "}";
    }
}
