package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Unit tests for {@link SessionRevocationService} with controlled clock. */
class SessionRevocationServiceTest {

    private static final Instant NOW = Instant.parse("2024-01-01T00:00:00Z");
    private static final String ACTOR_ID = "admin-1";
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final String SIGNED_AT = "2024-01-01T00:00:00Z";
    private static final String SIGNATURE = "valid-signature";

    private final SessionStore sessions = mock(SessionStore.class);
    private final SessionEvents events = mock(SessionEvents.class);
    private final DeviceSignedRequestVerifier signedRequests = mock(DeviceSignedRequestVerifier.class);
    private final TestClock clock = new TestClock(NOW);

    private final SessionRevocationService service = new SessionRevocationService(sessions, events, clock,
            signedRequests);

    private static class TestClock extends Clock {
        private Instant now;

        TestClock(Instant start) {
            this.now = start;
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

    private AssessmentSessionEntity activeSession() {
        return AssessmentSessionEntity.builder()
                .id(SESSION_ID)
                .studentId("student-1")
                .state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE)
                .build();
    }

    @Test
    void revokeByAdmin_validReason_revokesAndEmitsEvent() {
        var session = activeSession();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));

        service.revokeByAdmin(SESSION_ID, ACTOR_ID, "Student cheating detected");

        verify(sessions).update(session);
        verify(events).appendAfterCommit(eq(SESSION_ID), eq(SessionEventTypes.SESSION_REVOKED), any(Map.class));
    }

    @Test
    void revokeByAdmin_shortReason_throwsInvalidRequest() {
        assertThatThrownBy(() -> service.revokeByAdmin(SESSION_ID, ACTOR_ID, "abc"))
                .isInstanceOf(InvalidExchangeRequestException.class)
                .hasMessageContaining("reason must have between 5 and 500 characters");

        verify(sessions, never()).lockById(any());
    }

    @Test
    void revokeByAdmin_longReason_throwsInvalidRequest() {
        var longReason = "x".repeat(501);

        assertThatThrownBy(() -> service.revokeByAdmin(SESSION_ID, ACTOR_ID, longReason))
                .isInstanceOf(InvalidExchangeRequestException.class)
                .hasMessageContaining("reason must have between 5 and 500 characters");
    }

    @Test
    void revokeByAdmin_nullReason_throwsInvalidRequest() {
        assertThatThrownBy(() -> service.revokeByAdmin(SESSION_ID, ACTOR_ID, null))
                .isInstanceOf(InvalidExchangeRequestException.class)
                .hasMessageContaining("reason must have between 5 and 500 characters");
    }

    @Test
    void revokeByAdmin_inactiveSession_throwsNotActive() {
        var session = AssessmentSessionEntity.builder()
                .id(SESSION_ID)
                .studentId("student-1")
                .state(SessionState.ENDED)
                .liveness(SessionLiveness.OFFLINE)
                .build();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));

        assertThatThrownBy(() -> service.revokeByAdmin(SESSION_ID, ACTOR_ID, "Valid reason"))
                .isInstanceOf(SessionNotActiveException.class);
    }

    @Test
    void logout_validSignature_revokesAndEmitsEvent() {
        var session = activeSession();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));
        when(signedRequests.verify(eq(session), eq(SIGNED_AT), eq(SIGNATURE), any())).thenReturn(NOW);

        service.logout(SESSION_ID, SIGNED_AT, SIGNATURE);

        verify(sessions).update(session);
        verify(events).appendAfterCommit(eq(SESSION_ID), eq(SessionEventTypes.SESSION_REVOKED), any(Map.class));
    }

    @Test
    void logout_inactiveSession_throwsNotActive() {
        var session = AssessmentSessionEntity.builder()
                .id(SESSION_ID)
                .studentId("student-1")
                .state(SessionState.ENDED)
                .liveness(SessionLiveness.OFFLINE)
                .build();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));

        assertThatThrownBy(() -> service.logout(SESSION_ID, SIGNED_AT, SIGNATURE))
                .isInstanceOf(SessionNotActiveException.class);
    }

    @Test
    void logout_unknownSession_throwsNotFound() {
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.logout(SESSION_ID, SIGNED_AT, SIGNATURE))
                .isInstanceOf(SessionNotFoundException.class);
    }

    @Test
    void logout_invalidSignature_throwsException() {
        var session = activeSession();
        when(sessions.lockById(SESSION_ID)).thenReturn(Optional.of(session));
        when(signedRequests.verify(eq(session), eq(SIGNED_AT), eq(SIGNATURE), any()))
                .thenThrow(new RuntimeException("Invalid signature"));

        assertThatThrownBy(() -> service.logout(SESSION_ID, SIGNED_AT, SIGNATURE))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Invalid signature");
    }
}
