package ar.edu.utn.frc.tup.p4.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.outbox.service.OutboxPurgeService;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.OutboxPurgeResponse;
import java.time.LocalDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests verifying orchestration and scheduling delegation in {@link OutboxPurgeJob}.
 */
@ExtendWith(MockitoExtension.class)
class OutboxPurgeJobTest {

    @Mock
    private OutboxPurgeService purgeService;

    /** Scheduled job under test. */
    private OutboxPurgeJob purgeJob;

    /** Sets up job fixture before each test execution. */
    @BeforeEach
    void setUp() {
        purgeJob = new OutboxPurgeJob(purgeService);
    }

    /**
     * Verifies that the scheduled job delegates cleanly to OutboxPurgeService with null overrides
     * (triggering configured system defaults) and returns the total deleted record count.
     */
    @Test
    @DisplayName("Scheduled purge delegates execution to OutboxPurgeService using configured defaults")
    void purgeDelegatesToPurgeService() {
        LocalDateTime cutoff = LocalDateTime.parse("2026-10-05T12:00:00");
        when(purgeService.purge(null, null))
                .thenReturn(new OutboxPurgeResponse(5, 1, cutoff, 42L));

        int purged = purgeJob.purge();

        // Verify returned deleted count matches response
        assertThat(purged).isEqualTo(5);

        // Verify delegation with default parameters
        verify(purgeService).purge(null, null);
    }
}
