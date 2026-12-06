package com.utn.socialnotifications.notifications.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.integration.profile.InMemoryPerfilStatusProvider;
import com.utn.socialnotifications.notifications.integration.profile.StudentAccountStatus;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import com.utn.socialnotifications.notifications.repository.NotificationRepository;
import com.utn.socialnotifications.notifications.repository.ReminderDispatchLogRepository;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ReminderSchedulerTest {

    private InMemoryPerfilStatusProvider provider;
    private ReminderRuleEvaluator evaluator;
    private ReminderDispatchLogRepository reminderDispatchLogRepository;
    private NotificationTemplateEngine templateEngine;
    private NotificationRepository notificationRepository;
    private InAppChannel inAppChannel;
    private ReminderScheduler scheduler;

    @BeforeEach
    void setUp() {
        provider = new InMemoryPerfilStatusProvider();
        evaluator = mock(ReminderRuleEvaluator.class);
        reminderDispatchLogRepository = mock(ReminderDispatchLogRepository.class);
        templateEngine = mock(NotificationTemplateEngine.class);
        when(templateEngine.render(any(), any())).thenAnswer(invocation -> {
            String eventType = invocation.getArgument(0);
            return RenderedNotification.success(eventType, "TPL_" + eventType, 1,
                    eventType, "Body for " + eventType);
        });
        notificationRepository = mock(NotificationRepository.class);
        inAppChannel = mock(InAppChannel.class);

        scheduler = new ReminderScheduler(
                provider,
                evaluator,
                reminderDispatchLogRepository,
                templateEngine,
                notificationRepository,
                inAppChannel
        );
    }

    @Test
    void handlesEmptyStudentsListGracefully() {
        provider.configure(List.of());

        scheduler.runReminderJob();

        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
        verify(reminderDispatchLogRepository, never()).register(any(), any());
    }

    @Test
    void handlesProviderFailureGracefully() {
        provider.simulateFailureOnNextCall();

        scheduler.runReminderJob();

        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
    }

    @Test
    void dispatchesIncompleteProfileReminder() {
        UUID studentId = UUID.randomUUID();
        StudentAccountStatus status = new StudentAccountStatus(
                studentId, Organizations.ORG_A, Instant.now(), false, Instant.now());
        provider.configure(List.of(status));

        when(evaluator.evaluate(status)).thenReturn(List.of(ReminderEventType.INCOMPLETE_PROFILE));
        when(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);

        scheduler.runReminderJob();

        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        Notification saved = notificationCaptor.getValue();
        assertEquals("INCOMPLETE_PROFILE", saved.getEventType());
        assertNotNull(saved.getBody());

        verify(inAppChannel).send(saved);
        verify(reminderDispatchLogRepository).register(studentId, ReminderEventType.INCOMPLETE_PROFILE);
    }

    @Test
    void dispatchesPendingTourReminder() {
        UUID studentId = UUID.randomUUID();
        StudentAccountStatus status = new StudentAccountStatus(
                studentId, Organizations.ORG_A, Instant.now(), true, null);
        provider.configure(List.of(status));

        when(evaluator.evaluate(status)).thenReturn(List.of(ReminderEventType.PENDING_TOUR));
        when(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.PENDING_TOUR))
                .thenReturn(false);

        scheduler.runReminderJob();

        ArgumentCaptor<Notification> notificationCaptor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(notificationCaptor.capture());
        Notification saved = notificationCaptor.getValue();
        assertEquals("PENDING_TOUR", saved.getEventType());
        assertNotNull(saved.getBody());

        verify(inAppChannel).send(saved);
        verify(reminderDispatchLogRepository).register(studentId, ReminderEventType.PENDING_TOUR);
    }

    @Test
    void skipsNotificationWhenAllCompleted() {
        UUID studentId = UUID.randomUUID();
        StudentAccountStatus status = new StudentAccountStatus(
                studentId, Organizations.ORG_A, Instant.now(), true, Instant.now());
        provider.configure(List.of(status));

        when(evaluator.evaluate(status)).thenReturn(List.of());

        scheduler.runReminderJob();

        verify(notificationRepository, never()).save(any(Notification.class));
        verify(inAppChannel, never()).send(any(Notification.class));
        verify(reminderDispatchLogRepository, never()).register(any(), any());
    }

    @Test
    void doesNotDuplicateNotificationsWhenRunTwice() {
        UUID studentId = UUID.randomUUID();
        StudentAccountStatus status = new StudentAccountStatus(
                studentId, Organizations.ORG_A, Instant.now(), false, Instant.now());
        provider.configure(List.of(status));

        when(evaluator.evaluate(status)).thenReturn(List.of(ReminderEventType.INCOMPLETE_PROFILE));

        // First run: not yet dispatched
        when(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false)
                .thenReturn(true); // Second run: already dispatched

        scheduler.runReminderJob();
        scheduler.runReminderJob();

        verify(notificationRepository, times(1)).save(any(Notification.class));
        verify(inAppChannel, times(1)).send(any(Notification.class));
        verify(reminderDispatchLogRepository, times(1)).register(studentId, ReminderEventType.INCOMPLETE_PROFILE);
    }

    @Test
    void toleratesPartialFailureWithoutAbortingBatch() {
        UUID studentId1 = UUID.randomUUID();
        UUID studentId2 = UUID.randomUUID();

        StudentAccountStatus status1 = new StudentAccountStatus(
                studentId1, Organizations.ORG_A, Instant.now(), false, Instant.now());
        StudentAccountStatus status2 = new StudentAccountStatus(
                studentId2, Organizations.ORG_A, Instant.now(), false, Instant.now());

        provider.configure(List.of(status1, status2));

        when(evaluator.evaluate(status1)).thenReturn(List.of(ReminderEventType.INCOMPLETE_PROFILE));
        when(evaluator.evaluate(status2)).thenReturn(List.of(ReminderEventType.INCOMPLETE_PROFILE));

        when(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId1, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);
        when(reminderDispatchLogRepository.existsByStudentIdAndEventType(studentId2, ReminderEventType.INCOMPLETE_PROFILE))
                .thenReturn(false);

        // Simulate failure on student 1 registration
        doThrow(new RuntimeException("DB temporary glitch"))
                .when(reminderDispatchLogRepository).register(eq(studentId1), any());

        scheduler.runReminderJob();

        // Student 2 must still be processed and registered despite student 1 error
        verify(reminderDispatchLogRepository).register(studentId2, ReminderEventType.INCOMPLETE_PROFILE);
    }
}
