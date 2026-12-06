package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Appends {@code ATTEMPT_FROZEN} (CON-100) to the record of the attempt once the deadline job froze
 * it. The event goes to the SERVER stream of the newest session of the attempt; an attempt that
 * never paired has no stream, so nothing is appended. A failure is logged by {@link SessionEvents}
 * and never thrown: the freeze is already committed.
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class AttemptFrozenEvents {

    /** Where the sessions are. */
    private final SessionStore sessions;

    /** Appends the session events. */
    private final SessionEvents events;

    /**
     * Creates the helper.
     * @param sessionStore where the sessions are
     * @param sessionEvents appends the session events
     */
    public AttemptFrozenEvents(SessionStore sessionStore, SessionEvents sessionEvents) {
        this.sessions = sessionStore;
        this.events = sessionEvents;
    }

    /**
     * Appends the freeze of the deadline job to the record of the attempt.
     * @param attemptId the frozen attempt
     * @param submittedSha the frozen commit, null when the attempt closed without a delivery
     */
    public void appendDeadlineFreeze(String attemptId, String submittedSha) {
        UUID sessionId = sessions.latestOf(attemptId).map(session -> session.getId()).orElse(null);
        if (sessionId == null) {
            log.debug("Attempt {} has no session: ATTEMPT_FROZEN has no stream to go to", attemptId);
            return;
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("mode", AttemptEntity.FREEZE_MODE_AUTO_DEADLINE);
        if (submittedSha != null) {
            payload.put("submittedSha", submittedSha);
        }
        events.append(sessionId, SessionEventTypes.ATTEMPT_FROZEN, payload);
    }
}
