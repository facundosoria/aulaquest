package ar.edu.utn.frc.tup.p4.reporting.services.practice;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("PracticeSummarySyncJob")
class PracticeSummarySyncJobTest {

    @Mock
    private PracticeSummarySyncService syncService;

    @InjectMocks
    private PracticeSummarySyncJob job;

    @Test
    @DisplayName("run - refreshes the counts of every known course")
    void run_callsTheRefresh() {
        // WHEN
        job.run();

        // THEN
        verify(syncService).refreshAll();
    }

    @Test
    @DisplayName("run - a failure of the refresh is logged and never reaches the scheduler")
    void run_refreshFails_isSwallowed() {
        // GIVEN
        when(syncService.refreshAll()).thenThrow(new IllegalStateException("database down"));

        // WHEN / THEN
        assertDoesNotThrow(job::run);
    }
}
