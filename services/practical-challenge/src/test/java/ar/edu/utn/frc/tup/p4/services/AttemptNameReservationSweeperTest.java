package ar.edu.utn.frc.tup.p4.services;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AttemptNameReservationSweeperTest {

    private final AttemptNameReservationRecovery recovery = mock(AttemptNameReservationRecovery.class);

    private final AttemptNameReservationSweeper sweeper =
            new AttemptNameReservationSweeper(recovery, Duration.ofMinutes(2), Duration.ofHours(24));

    @Test
    void theFirstPassLooksBackTheWholeHistory() {
        sweeper.releaseOrphans();

        verify(recovery).releaseOrphans(Duration.ofMinutes(2), AttemptNameReservationSweeper.FIRST_PASS_LOOKBACK);
    }

    @Test
    void laterPassesStayInsideTheConfiguredWindow() {
        sweeper.releaseOrphans();
        sweeper.releaseOrphans();

        verify(recovery).releaseOrphans(Duration.ofMinutes(2), Duration.ofHours(24));
    }

    @Test
    void aFailureIsLoggedAndNeverEscapesTheScheduledPass() {
        doThrow(new IllegalStateException("database unavailable")).when(recovery).releaseOrphans(any(), any());

        assertThatCode(sweeper::releaseOrphans).doesNotThrowAnyException();
    }

    @Test
    void aGraceBelowTheSafetyBoundFailsTheStartInsteadOfReleasingLiveNames() {
        assertThatThrownBy(() -> new AttemptNameReservationSweeper(recovery, Duration.ofSeconds(1),
                Duration.ofHours(24)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PT30S");
    }

    @Test
    void aWindowThatWouldReleaseNothingFailsTheStart() {
        assertThatThrownBy(() -> new AttemptNameReservationSweeper(recovery, Duration.ofMinutes(2), Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max-age");
    }
}
