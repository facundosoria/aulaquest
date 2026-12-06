package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationDueNotifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The daily pass: it takes the cohorts starting six or seven days ahead and one failing cohort never stops the rest. */
@ExtendWith(MockitoExtension.class)
class CalibrationDueJobTest {

    @Mock
    private CourseCohortRepository cohortRepository;

    @Mock
    private CalibrationDueNotifier notifier;

    private CalibrationDueJob job(boolean enabled) {
        return new CalibrationDueJob(cohortRepository, notifier, enabled);
    }

    @Test
    void doesNothingWhenSwitchedOff() {
        job(false).run();

        verifyNoInteractions(cohortRepository, notifier);
    }

    @Test
    void announcesTheCohortsStartingSixOrSevenDaysAhead() {
        CourseCohort first = new CourseCohort();
        CourseCohort second = new CourseCohort();
        LocalDate weekAhead = LocalDate.now().plusDays(CalibrationDueNotifier.ALERT_WINDOW_DAYS);
        when(cohortRepository.findUsingAiWithoutCalibrationStartingBetween(
                CohortStatus.DRAFT, CalibrationStatus.APPROVED, weekAhead.minusDays(1), weekAhead))
                .thenReturn(List.of(first, second));

        job(true).run();

        verify(notifier).notifyIfDue(first);
        verify(notifier).notifyIfDue(second);
    }

    @Test
    void aFailingCohortDoesNotStopTheOthers() {
        CourseCohort failing = new CourseCohort();
        CourseCohort next = new CourseCohort();
        when(cohortRepository.findUsingAiWithoutCalibrationStartingBetween(any(), any(), any(), any()))
                .thenReturn(List.of(failing, next));
        doThrow(new IllegalStateException("boom")).when(notifier).notifyIfDue(failing);

        assertDoesNotThrow(() -> job(true).run());

        verify(notifier).notifyIfDue(next);
    }

    @Test
    void aFailedQueryIsLoggedNotThrown() {
        when(cohortRepository.findUsingAiWithoutCalibrationStartingBetween(any(), any(), any(), any()))
                .thenThrow(new IllegalStateException("boom"));

        assertDoesNotThrow(() -> job(true).run());
    }
}
