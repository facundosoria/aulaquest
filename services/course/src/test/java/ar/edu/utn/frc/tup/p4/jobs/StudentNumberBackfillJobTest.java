package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.services.enrollment.StudentNumberBackfillService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The scheduled entry point of the legajo backfill: it runs the pass and a failure never stops the next. */
@ExtendWith(MockitoExtension.class)
class StudentNumberBackfillJobTest {

    @Mock
    private StudentNumberBackfillService backfillService;

    @Test
    void runsOnePassOfTheBackfill() {
        new StudentNumberBackfillJob(backfillService).run();

        verify(backfillService).backfill();
    }

    @Test
    void aFailedPassIsLoggedNotThrown() {
        when(backfillService.backfill()).thenThrow(new IllegalStateException("boom"));

        assertDoesNotThrow(() -> new StudentNumberBackfillJob(backfillService).run());
    }
}
