package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortAiToggled;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class CohortAiToggledNotifierTest {

    @Mock
    private ApplicationEventPublisher applicationEvents;

    private CohortAiToggledNotifier notifier;

    private final UUID cohortId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        notifier = new CohortAiToggledNotifier(applicationEvents);
    }

    @Test
    void notifiesWhenAiEnabledChangesFromFalseToTrue() {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setAiEnabled(true);

        notifier.notifyIfChanged(cohort, false);

        ArgumentCaptor<CourseCohortAiToggled> captor = ArgumentCaptor.forClass(CourseCohortAiToggled.class);
        verify(applicationEvents).publishEvent(captor.capture());

        CourseCohortAiToggled event = captor.getValue();
        assertEquals(cohortId, event.courseCohortId());
        assertTrue(event.aiEnabled());
        assertNotNull(event.changedAt());
    }

    @Test
    void notifiesWhenAiEnabledChangesFromTrueToFalse() {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setAiEnabled(false);

        notifier.notifyIfChanged(cohort, true);

        ArgumentCaptor<CourseCohortAiToggled> captor = ArgumentCaptor.forClass(CourseCohortAiToggled.class);
        verify(applicationEvents).publishEvent(captor.capture());

        CourseCohortAiToggled event = captor.getValue();
        assertEquals(cohortId, event.courseCohortId());
        assertEquals(false, event.aiEnabled());
        assertNotNull(event.changedAt());
    }

    @Test
    void doesNotNotifyWhenAiEnabledDoesNotChange() {
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        cohort.setAiEnabled(true);

        notifier.notifyIfChanged(cohort, true);

        verify(applicationEvents, never()).publishEvent(any());
    }

    @Test
    void doesNotNotifyWhenCohortIsNull() {
        notifier.notifyIfChanged(null, true);
        verify(applicationEvents, never()).publishEvent(any());
    }
}
