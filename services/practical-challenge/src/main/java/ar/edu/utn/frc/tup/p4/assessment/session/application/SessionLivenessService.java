package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Keeps the connection state of the sessions (SES-008): online while signals
 * arrive, offline after three silent intervals. It never touches the attempt nor
 * its deadline (SES-009), and going offline is no penalty. Every change locks the
 * row and re-checks, so a signal and the sweeper never leave a stale state.
 */
@Service
public class SessionLivenessService {

    /** Heartbeat intervals without a signal before a session is offline (CON-204). */
    private static final int MISSED_INTERVALS = 3;

    /** Sessions. */
    private final SessionStore sessions;

    /** Where the session events go. */
    private final SessionEvents events;

    /** Module configuration. */
    private final AssessmentProperties properties;

    /**
     * Creates the service.
     * @param sessionStore sessions
     * @param sessionEvents where the session events go
     * @param assessmentProperties module configuration
     */
    public SessionLivenessService(SessionStore sessionStore, SessionEvents sessionEvents,
            AssessmentProperties assessmentProperties) {
        this.sessions = sessionStore;
        this.events = sessionEvents;
        this.properties = assessmentProperties;
    }

    /**
     * Records a signal of the app. Activity routes call it for each accepted batch.
     * @param sessionId the session
     * @param serverTs when the server received the signal
     */
    @Transactional
    public void recordSignal(UUID sessionId, Instant serverTs) {
        sessions.lockById(sessionId).ifPresent(session -> {
            if (session.recordSignal(serverTs)) {
                events.appendAfterCommit(sessionId, SessionEventTypes.SESSION_STATE_CHANGED,
                        Map.of("from", "OFFLINE", "to", "ONLINE"));
            }
            sessions.update(session);
        });
    }

    /**
     * Records that the desktop app finished preparing (images and
     * workspace) and is ready to clone. It also proves the app is alive,
     * so it counts as a connection signal. The first moment is kept: the
     * app repeats it on every activation wait and nothing changes.
     * @param sessionId the session
     * @param serverTs when the server received the signal
     */
    @Transactional
    public void recordDesktopReady(UUID sessionId, Instant serverTs) {
        sessions.lockById(sessionId).ifPresent(session -> {
            if (session.recordSignal(serverTs)) {
                events.appendAfterCommit(sessionId, SessionEventTypes.SESSION_STATE_CHANGED,
                        Map.of("from", "OFFLINE", "to", "ONLINE"));
            }
            session.recordDesktopReady(serverTs);
            sessions.update(session);
        });
    }

    /**
     * Gives the online sessions that look silent.
     * @param now the current moment
     * @return their ids
     */
    public List<UUID> silentSessionIds(Instant now) {
        return sessions.silentIds(threshold(now));
    }

    /**
     * Marks a session offline if it is still silent once its row is locked. A signal
     * that committed in the meantime wins.
     * @param sessionId the session
     * @param now the current moment
     * @return true when the session went offline
     */
    @Transactional
    public boolean markOfflineIfSilent(UUID sessionId, Instant now) {
        return sessions.lockById(sessionId).map(session -> {
            boolean wentOffline = session.goOfflineIfSilent(threshold(now));
            if (wentOffline) {
                sessions.update(session);
                events.appendAfterCommit(sessionId, SessionEventTypes.SESSION_STATE_CHANGED,
                        Map.of("from", "ONLINE", "to", "OFFLINE"));
            }
            return wentOffline;
        }).orElse(false);
    }

    /** Shared cutoff used by both the transition sweep and the population collector.
     * @param now observation time
     * @return instant strictly before which a signal is silent
     */
    public Instant threshold(Instant now) {
        return now.minusSeconds((long) MISSED_INTERVALS * properties.session().heartbeatIntervalSec());
    }
}
