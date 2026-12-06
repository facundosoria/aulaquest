package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClose;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptClosePort;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Ends the sessions whose time is over (SES-011). A session ends when its attempt
 * closed and the grace for pending activity is over, and expires when its token
 * lifetime elapsed with no close. An ended session never becomes active again.
 */
@Service
public class SessionCloseService {

    /** Sessions. */
    private final SessionStore sessions;

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Close of the attempts: the real read side; the write side is HU-25 and HU-26. */
    private final AttemptClosePort closes;

    /** Where the session events go. */
    private final SessionEvents events;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /**
     * Creates the service.
     * @param sessionStore sessions
     * @param attemptRepository attempts of the students
     * @param closePort close of the attempts
     * @param sessionEvents where the session events go
     * @param assessmentProperties module configuration
     */
    public SessionCloseService(SessionStore sessionStore, AttemptJpaRepository attemptRepository,
            AttemptClosePort closePort, SessionEvents sessionEvents, AssessmentProperties assessmentProperties) {
        this.sessions = sessionStore;
        this.attempts = attemptRepository;
        this.closes = closePort;
        this.events = sessionEvents;
        this.properties = assessmentProperties;
    }

    /**
     * Gives the sessions that may be due to end.
     * @return the ids of the active sessions
     */
    public List<UUID> activeSessionIds() {
        return sessions.activeIds();
    }

    /**
     * Ends or expires a session if its time is over, once its row is locked. Running
     * it again does nothing.
     * @param sessionId the session
     * @param now the current moment
     * @return true when the session ended or expired
     */
    @Transactional
    public boolean endIfDue(UUID sessionId, Instant now) {
        return sessions.lockById(sessionId).filter(session -> session.isActive()).map(session -> {
            Optional<AttemptClose> close = attempts.findById(session.getAttemptId()).flatMap(closes::closeOf);
            if (close.isPresent() && !now.isBefore(close.get().closedAt().plus(properties.session().flushGrace()))) {
                session.end(close.get().reason(), close.get().closedAt());
                sessions.update(session);
                events.appendAfterCommit(sessionId, SessionEventTypes.SESSION_ENDED,
                        Map.of("reason", close.get().reason().name()));
                return true;
            }
            if (close.isEmpty() && !now.isBefore(session.getTokenExpiresAt())) {
                session.expire(now);
                sessions.update(session);
                return true;
            }
            return false;
        }).orElse(false);
    }
}
