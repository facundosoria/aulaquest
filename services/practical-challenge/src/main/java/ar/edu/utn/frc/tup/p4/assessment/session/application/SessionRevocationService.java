package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

/**
 * Closes a session early: an administrator revokes it (SES-007) or the student
 * logs out (SES-010). The row is locked, the attempt is never touched, and
 * the event is appended after the commit.
 */
@Service
public class SessionRevocationService {

    /** Purpose-specific signed content prefix for device logout. */
    public static final String LOGOUT_SIGNED_PREFIX = "tpi-assessment-logout\n";

    /** Fewest characters of the reason of a revocation. */
    private static final int MIN_REASON = 5;

    /** Most characters of the reason of a revocation. */
    private static final int MAX_REASON = 500;

    /** Sessions. */
    private final SessionStore sessions;

    /** Where the session events go. */
    private final SessionEvents events;

    /** Time source. */
    private final Clock clock;

    /** Validates the paired device signature and anti-replay timestamp. */
    private final DeviceSignedRequestVerifier signedRequests;

    /**
     * Creates the service.
     * @param sessionStore sessions
     * @param sessionEvents where the session events go
     * @param timeSource time source
     * @param signedRequestVerifier validates paired device signatures
     */
    public SessionRevocationService(SessionStore sessionStore, SessionEvents sessionEvents, Clock timeSource,
            DeviceSignedRequestVerifier signedRequestVerifier) {
        this.sessions = sessionStore;
        this.events = sessionEvents;
        this.clock = timeSource;
        this.signedRequests = signedRequestVerifier;
    }

    /**
     * Revokes a session on behalf of an administrator.
     * @param sessionId the session
     * @param actorId who revokes it
     * @param reason why, 5 to 500 characters; kept as the note of the end
     */
    @Transactional
    public void revokeByAdmin(UUID sessionId, String actorId, String reason) {
        String note = reason == null ? "" : reason.trim();
        if (note.length() < MIN_REASON || note.length() > MAX_REASON) {
            throw new InvalidExchangeRequestException("reason must have between 5 and 500 characters", "reason",
                    PracticalErrorCode.VALIDATION_OUT_OF_RANGE, Map.of("min", MIN_REASON, "max", MAX_REASON));
        }
        revoke(sessionId, SessionEndReason.ADMIN, actorId, note);
    }

    /**
     * Logs a session out after verifying the paired device signature.
     * @param sessionId the session, taken from the checked token
     * @param signedAt signing timestamp
     * @param signature Ed25519 signature of the logout request
     */
    @Transactional
    public void logout(UUID sessionId, String signedAt, String signature) {
        AssessmentSessionEntity session = sessions.lockById(sessionId).orElseThrow(SessionNotFoundException::new);
        if (!session.isActive()) {
            throw new SessionNotActiveException();
        }
        signedRequests.verify(session, signedAt, signature, LOGOUT_SIGNED_PREFIX);
        session.revoke(SessionEndReason.LOGOUT, session.getStudentId(), null, clock.instant());
        sessions.update(session);
        events.appendAfterCommit(sessionId, SessionEventTypes.SESSION_REVOKED,
                Map.of("reason", SessionEndReason.LOGOUT.name(), "actorId", session.getStudentId()));
    }

    private void revoke(UUID sessionId, SessionEndReason reason, String actorId, String note) {
        AssessmentSessionEntity session = sessions.lockById(sessionId).orElseThrow(SessionNotFoundException::new);
        if (!session.isActive()) {
            throw new SessionNotActiveException();
        }
        session.revoke(reason, actorId, note, clock.instant());
        sessions.update(session);
        events.appendAfterCommit(sessionId, SessionEventTypes.SESSION_REVOKED, Map.of("reason", reason.name(), "actorId", actorId));
    }
}
