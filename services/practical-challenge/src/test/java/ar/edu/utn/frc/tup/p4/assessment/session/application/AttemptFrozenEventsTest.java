package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SES-015: ATTEMPT_FROZEN(AUTO_DEADLINE) goes to the newest session of the attempt, with no secret. */
class AttemptFrozenEventsTest {

    private final SessionStore sessions = mock(SessionStore.class);
    private final SessionEvents events = mock(SessionEvents.class);
    private final AttemptFrozenEvents frozenEvents = new AttemptFrozenEvents(sessions, events);
    private final UUID sessionId = UUID.randomUUID();

    private void sessionExists() {
        AssessmentSessionEntity session = mock(AssessmentSessionEntity.class);
        when(session.getId()).thenReturn(sessionId);
        when(sessions.latestOf("attempt-1")).thenReturn(Optional.of(session));
    }

    @Test
    void theEventCarriesTheModeAndTheFrozenSha() {
        sessionExists();

        frozenEvents.appendDeadlineFreeze("attempt-1", "sha-1");

        verify(events).append(sessionId, SessionEventTypes.ATTEMPT_FROZEN,
                Map.of("mode", "AUTO_DEADLINE", "submittedSha", "sha-1"));
    }

    @Test
    void withoutADeliveryTheShaIsAbsent() {
        sessionExists();

        frozenEvents.appendDeadlineFreeze("attempt-1", null);

        verify(events).append(sessionId, SessionEventTypes.ATTEMPT_FROZEN, Map.of("mode", "AUTO_DEADLINE"));
    }

    @Test
    void anAttemptThatNeverPairedHasNoStreamAndNothingIsAppended() {
        when(sessions.latestOf("attempt-1")).thenReturn(Optional.empty());

        frozenEvents.appendDeadlineFreeze("attempt-1", "sha-1");

        verify(events, never()).append(any(), any(), any());
    }
}
