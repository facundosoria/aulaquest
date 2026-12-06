package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for {@link SessionLivenessService} with controlled clock. */
class SessionLivenessServiceTest {

    private static final Instant NOW = Instant.parse("2024-01-01T00:00:00Z");
    private static final int HEARTBEAT_SEC = 20;
    private static final UUID SESSION_ID = UUID.randomUUID();

    private final SessionStore sessions = mock(SessionStore.class);
    private final SessionEvents events = mock(SessionEvents.class);
    private final AssessmentProperties properties = mock(AssessmentProperties.class);

    private final SessionLivenessService service = new SessionLivenessService(sessions, events, properties);

    private AssessmentSessionEntity activeOnlineSession() {
        return AssessmentSessionEntity.builder()
                .id(SESSION_ID)
                .state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE)
                .lastSignalAt(NOW.minusSeconds(10))
                .build();
    }

    private AssessmentSessionEntity activeOfflineSession() {
        return AssessmentSessionEntity.builder()
                .id(SESSION_ID)
                .state(SessionState.ACTIVE)
                .liveness(SessionLiveness.OFFLINE)
                .lastSignalAt(NOW.minusSeconds(10))
                .build();
    }

    private void mockProperties() {
        AssessmentProperties.Session sessionProps = mock(AssessmentProperties.Session.class);
        when(sessionProps.heartbeatIntervalSec()).thenReturn(HEARTBEAT_SEC);
        when(properties.session()).thenReturn(sessionProps);
    }

    @Test
    void recordSignal_onlineSession_noEventEmitted() {
        mockProperties();
        var session = activeOnlineSession();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));

        service.recordSignal(SESSION_ID, NOW);

        verify(sessions).update(session);
        verify(events, never()).appendAfterCommit(any(), any(), any());
    }

    @Test
    void recordSignal_offlineSession_emitsOfflineToOnline() {
        mockProperties();
        var session = activeOfflineSession();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));

        service.recordSignal(SESSION_ID, NOW);

        verify(sessions).update(session);
        verify(events).appendAfterCommit(eq(SESSION_ID), eq(SessionEventTypes.SESSION_STATE_CHANGED),
                any(Map.class));
    }

    @Test
    void recordDesktopReady_recordsTheFirstMomentAndCountsAsASignal() {
        var session = activeOfflineSession();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));

        service.recordDesktopReady(SESSION_ID, NOW);
        service.recordDesktopReady(SESSION_ID, NOW.plusSeconds(30));

        assertThat(session.getDesktopReadyAt()).isEqualTo(NOW);
        assertThat(session.getLastSignalAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(session.getLiveness()).isEqualTo(SessionLiveness.ONLINE);
        verify(events).appendAfterCommit(eq(SESSION_ID), eq(SessionEventTypes.SESSION_STATE_CHANGED),
                any(Map.class));
        verify(sessions, times(2)).update(session);
    }

    @Test
    void recordDesktopReady_unknownSession_noInteraction() {
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.empty());

        service.recordDesktopReady(SESSION_ID, NOW);

        verify(sessions, never()).update(any());
    }

    @Test
    void recordSignal_unknownSession_noInteraction() {
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.empty());

        service.recordSignal(SESSION_ID, NOW);

        verify(sessions, never()).update(any());
        verify(events, never()).appendAfterCommit(any(), any(), any());
    }

    @Test
    void silentSessionIds_delegatesToStoreWithCorrectThreshold() {
        mockProperties();
        var threshold = NOW.minusSeconds(3L * HEARTBEAT_SEC);
        when(sessions.silentIds(threshold)).thenReturn(List.of(SESSION_ID));

        var result = service.silentSessionIds(NOW);

        assertThat(result).containsExactly(SESSION_ID);
        verify(sessions).silentIds(threshold);
    }

    @Test
    void markOfflineIfSilent_silentSession_marksOffline() {
        mockProperties();
        var session = AssessmentSessionEntity.builder()
                .id(SESSION_ID)
                .state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE)
                .lastSignalAt(NOW.minusSeconds(120))
                .build();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));

        var result = service.markOfflineIfSilent(SESSION_ID, NOW);

        assertThat(result).isTrue();
        verify(sessions).update(session);
        verify(events).appendAfterCommit(eq(SESSION_ID), eq(SessionEventTypes.SESSION_STATE_CHANGED),
                any(Map.class));
    }

    @Test
    void markOfflineIfSilent_activeSession_keepsOnline() {
        mockProperties();
        var session = activeOnlineSession();
        session.recordSignal(NOW.minusSeconds(5));
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));

        var result = service.markOfflineIfSilent(SESSION_ID, NOW);

        assertThat(result).isFalse();
        verify(sessions, never()).update(any());
        verify(events, never()).appendAfterCommit(any(), any(), any());
    }

    @Test
    void markOfflineIfSilent_unknownSession_returnsFalse() {
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.empty());

        var result = service.markOfflineIfSilent(SESSION_ID, NOW);

        assertThat(result).isFalse();
        verify(sessions, never()).update(any());
        verify(events, never()).appendAfterCommit(any(), any(), any());
    }
}
