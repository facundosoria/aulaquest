package ar.edu.utn.frc.tup.p4.assessment.session.application;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for {@link SessionSweeper} with controlled clock. */
class SessionSweeperTest {

    private static final Instant NOW = Instant.parse("2024-01-01T00:00:00Z");
    private static final UUID SESSION_1 = UUID.randomUUID();
    private static final UUID SESSION_2 = UUID.randomUUID();

    private final SessionLivenessService liveness = mock(SessionLivenessService.class);
    private final SessionCloseService closure = mock(SessionCloseService.class);
    private final SessionMetrics metrics = mock(SessionMetrics.class);
    private final TestClock clock = new TestClock(NOW);

    private final SessionSweeper sweeper = new SessionSweeper(liveness, closure, clock, metrics);

    private static class TestClock extends Clock {
        private Instant now;

        TestClock(Instant start) {
            this.now = start;
        }

        void advance(Duration duration) {
            this.now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @Test
    void sweepLiveness_marksOfflineSilentSessions() {
        when(liveness.silentSessionIds(NOW)).thenReturn(List.of(SESSION_1, SESSION_2));
        when(liveness.markOfflineIfSilent(any(), any())).thenReturn(true);

        sweeper.sweepLiveness();

        verify(liveness).markOfflineIfSilent(eq(SESSION_1), eq(NOW));
        verify(liveness).markOfflineIfSilent(eq(SESSION_2), eq(NOW));
    }

    @Test
    void sweepLiveness_catchesExceptionAndContinues() {
        when(liveness.silentSessionIds(NOW)).thenReturn(List.of(SESSION_1, SESSION_2));
        when(liveness.markOfflineIfSilent(eq(SESSION_1), any())).thenThrow(new RuntimeException("db error"));
        when(liveness.markOfflineIfSilent(eq(SESSION_2), any())).thenReturn(true);

        sweeper.sweepLiveness();

        verify(metrics).sweepFailed("liveness");
        verify(liveness).markOfflineIfSilent(eq(SESSION_2), eq(NOW));
    }

    @Test
    void sweepClosures_endsDueSessions() {
        when(closure.activeSessionIds()).thenReturn(List.of(SESSION_1, SESSION_2));
        when(closure.endIfDue(any(), any())).thenReturn(true);

        sweeper.sweepClosures();

        verify(closure).endIfDue(eq(SESSION_1), eq(NOW));
        verify(closure).endIfDue(eq(SESSION_2), eq(NOW));
    }

    @Test
    void sweepClosures_catchesExceptionAndContinues() {
        when(closure.activeSessionIds()).thenReturn(List.of(SESSION_1, SESSION_2));
        when(closure.endIfDue(eq(SESSION_1), any())).thenThrow(new RuntimeException("db error"));
        when(closure.endIfDue(eq(SESSION_2), any())).thenReturn(true);

        sweeper.sweepClosures();

        verify(metrics).sweepFailed("closure");
        verify(closure).endIfDue(eq(SESSION_2), eq(NOW));
    }

    @Test
    void sweepLiveness_emptyListDoesNothing() {
        when(liveness.silentSessionIds(NOW)).thenReturn(List.of());

        sweeper.sweepLiveness();

        verify(liveness, never()).markOfflineIfSilent(any(), any());
    }

    @Test
    void sweepClosures_emptyListDoesNothing() {
        when(closure.activeSessionIds()).thenReturn(List.of());

        sweeper.sweepClosures();

        verify(closure, never()).endIfDue(any(), any());
    }
}
