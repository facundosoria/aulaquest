package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The bounded sweeper that retries frozen SQL corrections while Sandbox is unavailable.
 */
class PendingSqlCorrectionRetrierTest {

    private final InlineAttemptService attempts = mock(InlineAttemptService.class);

    private final SqlFeature sql = mock(SqlFeature.class);

    private final PendingSqlCorrectionRetrier retrier = new PendingSqlCorrectionRetrier(attempts, sql, 25,
            Duration.ofMinutes(1));

    @Test
    void retriesThePendingBatchAndCountsTheOnesThatGotAQuality() {
        when(sql.isEnabled()).thenReturn(true);
        when(attempts.pendingCorrectionIds(any(Instant.class), eq(25))).thenReturn(List.of("attempt-a", "attempt-b"));
        when(attempts.retryPendingCorrection("attempt-a")).thenReturn(true);
        when(attempts.retryPendingCorrection("attempt-b")).thenReturn(false);

        retrier.retryPending();

        verify(attempts).retryPendingCorrection("attempt-a");
        verify(attempts).retryPendingCorrection("attempt-b");
    }

    @Test
    void aFailingAttemptDoesNotStopTheOthersAndNeverEscapesTheRun() {
        when(sql.isEnabled()).thenReturn(true);
        when(attempts.pendingCorrectionIds(any(Instant.class), eq(25))).thenReturn(List.of("attempt-a", "attempt-b"));
        when(attempts.retryPendingCorrection("attempt-a")).thenThrow(new IllegalStateException("sandbox down"));
        when(attempts.retryPendingCorrection("attempt-b")).thenReturn(true);

        assertThatCode(retrier::retryPending).doesNotThrowAnyException();

        verify(attempts).retryPendingCorrection("attempt-b");
    }

    @Test
    void doesNothingWhileSqlIsSwitchedOff() {
        when(sql.isEnabled()).thenReturn(false);

        retrier.retryPending();

        verifyNoInteractions(attempts);
    }
}
