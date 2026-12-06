package com.utn.tpi.roadmap.services;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Una actividad fallida no solicita premios de una racha que no se pudo registrar. */
class ActivityDayEventListenerTest {
    @Test
    void registeredEventFollowsTheSuccessfulActivityWrite() {
        ActivityDayService days = mock(ActivityDayService.class);
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        UUID student = UUID.randomUUID();
        UUID course = UUID.randomUUID();
        new ActivityDayEventListener(days, events).onRequested(new ActivityDayService.Requested(student, course));
        var order = inOrder(days, events);
        order.verify(days).registerNow(student, course);
        order.verify(events).publishEvent(new ActivityDayEventListener.Registered(student, course));
        order.verifyNoMoreInteractions();
    }

    @Test
    void failedActivityDoesNotPublishAnAwardRequestOrFailTheAlreadyCommittedReading() {
        ActivityDayService days = mock(ActivityDayService.class);
        ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        UUID student = UUID.randomUUID();
        UUID course = UUID.randomUUID();
        doThrow(new IllegalStateException("write failed")).when(days).registerNow(student, course);
        ActivityDayEventListener listener = new ActivityDayEventListener(days, events);
        assertThatCode(() -> listener.onRequested(new ActivityDayService.Requested(student, course)))
                .doesNotThrowAnyException();
        verifyNoInteractions(events);
    }
}
