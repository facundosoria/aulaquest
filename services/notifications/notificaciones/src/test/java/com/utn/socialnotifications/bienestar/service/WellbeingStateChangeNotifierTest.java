package com.utn.socialnotifications.bienestar.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.bienestar.model.WellbeingParams;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.BaseThresholds;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Hysteresis;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.MessageRules;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Weights;
import com.utn.socialnotifications.bienestar.model.WellbeingParams.Windows;
import com.utn.socialnotifications.bienestar.model.WellbeingState;
import com.utn.socialnotifications.bienestar.model.WellbeingStateChange;
import com.utn.socialnotifications.bienestar.repository.WellbeingStateChangeRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingStateChangeNotifier.NotificationDispatchEvent;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.notifications.service.NotificationService;
import com.utn.socialnotifications.shared.dto.EventEnvelope;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.support.Acknowledgment;

class WellbeingStateChangeNotifierTest {

    private static final UUID STUDENT = UUID.randomUUID();
    private static final UUID COURSE = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-17T10:00:00Z");
    private static final Clock FIXED = Clock.fixed(NOW, ZoneOffset.UTC);

    private NotificationService notificationService;
    private WellbeingStateChangeRepository stateChanges;
    private CourseProjectionRepository courseProjections;
    private ApplicationEventPublisher publisher;
    private WellbeingStateChangeNotifier notifier;

    @BeforeEach
    void setUp() {
        notificationService = mock(NotificationService.class);
        WellbeingConfigService configService = mock(WellbeingConfigService.class);
        when(configService.currentParams()).thenReturn(params());
        stateChanges = mock(WellbeingStateChangeRepository.class);
        courseProjections = mock(CourseProjectionRepository.class);
        publisher = mock(ApplicationEventPublisher.class);
        when(stateChanges.findById(any())).thenReturn(Optional.empty());
        notifier = new WellbeingStateChangeNotifier(notificationService, configService, stateChanges,
                courseProjections, FIXED, publisher);
    }

    /**
     * Simulates the AFTER_COMMIT callback: captures the published event and dispatches it.
     * In unit tests the Spring transaction machinery is absent, so this step is manual.
     */
    @SuppressWarnings("unchecked")
    private void fireAfterCommit() {
        ArgumentCaptor<NotificationDispatchEvent> eventCaptor =
                ArgumentCaptor.forClass(NotificationDispatchEvent.class);
        verify(publisher).publishEvent(eventCaptor.capture());
        notifier.dispatchAfterCommit(eventCaptor.getValue());
    }

    @Test
    void doesNotNotifyWhenTheCourseIsNotProjected() {
        when(courseProjections.findById(COURSE)).thenReturn(Optional.empty());

        assertFalse(notifier.notifyChange(change(WellbeingState.TRISTE, WellbeingState.NEUTRO)));
        verifyNoInteractions(notificationService);
    }

    @Test
    void doesNotNotifyWhenTheCourseIsNotRunning() {
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ARCHIVED, NOW)));

        assertFalse(notifier.notifyChange(change(WellbeingState.NEUTRO, WellbeingState.FELIZ)));
        verifyNoInteractions(notificationService);
    }

    @Test
    void respectsTheWeeklyCap() {
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, NOW)));
        when(stateChanges.countByStudentIdAndCourseIdAndNotifiedTrueAndOccurredAtAfter(any(), any(), any()))
                .thenReturn(1L);

        assertFalse(notifier.notifyChange(change(WellbeingState.TRISTE, WellbeingState.NEUTRO)));
        verifyNoInteractions(notificationService);
    }

    @Test
    void dispatchesTheChangeWithTheStoredEventIdAndItsText() {
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, NOW)));
        when(stateChanges.countByStudentIdAndCourseIdAndNotifiedTrueAndOccurredAtAfter(any(), any(), any()))
                .thenReturn(0L);
        WellbeingStateChange change = change(WellbeingState.TRISTE, WellbeingState.NEUTRO);

        assertTrue(notifier.notifyChange(change));
        fireAfterCommit();

        ArgumentCaptor<EventEnvelope> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(notificationService).processEvent(envelope.capture(), any(Acknowledgment.class), anySet());
        assertEquals(change.getNotificationEventId(), envelope.getValue().eventId());
        assertEquals(WellbeingStateChangeNotifier.EVENT_TYPE, envelope.getValue().eventType());
        assertEquals(1, envelope.getValue().eventVersion());
        Map<?, ?> payload = (Map<?, ?>) envelope.getValue().payload();
        assertEquals(STUDENT.toString(), payload.get("student_id"));
        assertEquals(COURSE.toString(), payload.get("course_id"));
        assertEquals("tu curso", payload.get("course_name"));
        assertEquals(45, payload.get("score"));
        assertEquals("TRISTE", payload.get("previous_state"));
        assertEquals("NEUTRO", payload.get("new_state"));
        assertEquals("¡Mejoraste! Pasaste de Triste a Neutro en tu curso.", payload.get("mensaje"));
    }

    @Test
    void carriesTheOrganizationOfTheCourseInTheEnvelope() {
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, Organizations.ORG_B, CourseStatus.ACTIVE, NOW)));
        when(stateChanges.countByStudentIdAndCourseIdAndNotifiedTrueAndOccurredAtAfter(any(), any(), any()))
                .thenReturn(0L);

        assertTrue(notifier.notifyChange(change(WellbeingState.TRISTE, WellbeingState.NEUTRO)));
        fireAfterCommit();

        ArgumentCaptor<EventEnvelope> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(notificationService).processEvent(envelope.capture(), any(Acknowledgment.class), anySet());
        assertEquals(Organizations.ORG_B, envelope.getValue().organizationId());
    }

    @Test
    void usesTheCourseNameWhenTheProjectionHasOne() {
        CourseProjection projection = new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, NOW);
        projection.rememberName("Algoritmos", NOW);
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(projection));
        when(stateChanges.countByStudentIdAndCourseIdAndNotifiedTrueAndOccurredAtAfter(any(), any(), any()))
                .thenReturn(0L);

        assertTrue(notifier.notifyChange(change(WellbeingState.TRISTE, WellbeingState.NEUTRO)));
        fireAfterCommit();

        ArgumentCaptor<EventEnvelope> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(notificationService).processEvent(envelope.capture(), any(Acknowledgment.class), anySet());
        Map<?, ?> payload = (Map<?, ?>) envelope.getValue().payload();
        assertEquals("¡Mejoraste! Pasaste de Triste a Neutro en Algoritmos.", payload.get("mensaje"));
    }

    @Test
    void resolvesTheDownwardTexts() {
        when(courseProjections.findById(COURSE)).thenReturn(Optional.of(
                new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, NOW)));
        when(stateChanges.countByStudentIdAndCourseIdAndNotifiedTrueAndOccurredAtAfter(any(), any(), any()))
                .thenReturn(0L);

        assertTrue(notifier.notifyChange(change(WellbeingState.NEUTRO, WellbeingState.TRISTE)));
        assertTrue(notifier.notifyChange(change(WellbeingState.FELIZ, WellbeingState.NEUTRO)));
        assertTrue(notifier.notifyChange(change(WellbeingState.NEUTRO, WellbeingState.FELIZ)));

        ArgumentCaptor<NotificationDispatchEvent> dispatched =
                ArgumentCaptor.forClass(NotificationDispatchEvent.class);
        verify(publisher, org.mockito.Mockito.times(3)).publishEvent(dispatched.capture());
        dispatched.getAllValues().forEach(notifier::dispatchAfterCommit);

        ArgumentCaptor<EventEnvelope> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(notificationService, org.mockito.Mockito.times(3))
                .processEvent(envelope.capture(), any(Acknowledgment.class), anySet());
        assertEquals("Tu estado en tu curso bajó. Entrá a tu perfil y mirá por dónde retomar.",
                mensaje(envelope.getAllValues().get(0)));
        assertEquals("Tu estado en tu curso bajó a Neutro. Mirá qué podés mejorar desde tu perfil.",
                mensaje(envelope.getAllValues().get(1)));
        assertEquals("¡Llegaste a Feliz en tu curso! Seguí con ese ritmo.",
                mensaje(envelope.getAllValues().get(2)));
    }

    private static String mensaje(final EventEnvelope envelope) {
        return (String) ((Map<?, ?>) envelope.payload()).get("mensaje");
    }

    private static WellbeingStateChange change(final WellbeingState from, final WellbeingState to) {
        return new WellbeingStateChange(STUDENT, COURSE, from, to, 45, NOW);
    }

    private static WellbeingParams params() {
        return new WellbeingParams(
                new Weights(new BigDecimal("0.300"), new BigDecimal("0.300"),
                        new BigDecimal("0.200"), new BigDecimal("0.200")),
                new BaseThresholds(39, 70),
                new Hysteresis(42, 37, 72, 65),
                new Windows(4, 5),
                new MessageRules(10, 2, 1, 5, null),
                "America/Argentina/Buenos_Aires", 0L);
    }
}
