package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Keeps the sessions and the consents of the assessment module. It takes part in
 * the transaction of its caller.
 */
@Component
public class SessionStore implements ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionValidationPort {

    /** Sessions. */
    private final AssessmentSessionJpaRepository sessions;

    /** Consents. */
    private final AssessmentConsentJpaRepository consents;

    /**
     * Creates the store.
     * @param sessionRepository sessions
     * @param consentRepository consents
     */
    public SessionStore(AssessmentSessionJpaRepository sessionRepository,
            AssessmentConsentJpaRepository consentRepository) {
        this.sessions = sessionRepository;
        this.consents = consentRepository;
    }

    /**
     * Finds the active session of an attempt and locks its row.
     * @param attemptId the attempt
     * @return the active session, when there is one
     */
    @Override
    public Optional<AssessmentSessionEntity> lockActive(String attemptId) {
        return sessions.findByActiveAttemptId(attemptId);
    }

    /**
     * Finds the active session of an attempt without locking its row.
     * @param attemptId the attempt
     * @return the active session, when there is one
     */
    @Override
    public Optional<AssessmentSessionEntity> activeOf(String attemptId) {
        return sessions.findActiveByAttemptId(attemptId);
    }

    /**
     * Finds the newest session of an attempt, whatever its state.
     * @param attemptId the attempt
     * @return the newest session, when there is one
     */
    @Override
    public Optional<AssessmentSessionEntity> latestOf(String attemptId) {
        return sessions.findNewestByAttemptId(attemptId);
    }

    /**
     * Records a consent.
     * @param consent the consent
     */
    @Override
    public void saveConsent(AssessmentConsentEntity consent) {
        consents.save(consent);
    }

    /**
     * Saves a new session and flushes, so a violation of the one-active-session
     * rule surfaces here and not at commit.
     * @param session the session
     * @return the saved session
     */
    @Override
    public AssessmentSessionEntity save(AssessmentSessionEntity session) {
        return sessions.saveAndFlush(session);
    }

    /**
     * Gives the ids of the active sessions that are online but silent since a moment.
     * @param threshold the latest last-signal time that counts as silence
     * @return the ids
     */
    @Override
    public List<UUID> silentIds(Instant threshold) {
        return sessions.findIdsSilentSince(SessionState.ACTIVE, SessionLiveness.ONLINE, threshold);
    }

    /**
     * Gives the ids of the active sessions.
     * @return the ids
     */
    @Override
    public List<UUID> activeIds() {
        return sessions.findIdsByState(SessionState.ACTIVE);
    }

    /**
     * Finds a session by its id.
     * @param sessionId the session
     * @return the session, when it exists
     */
    @Override
    public Optional<AssessmentSessionEntity> findById(UUID sessionId) {
        return sessions.findById(sessionId);
    }

    /**
     * Finds a session and locks its row until the end of the transaction.
     * @param sessionId the session
     * @return the session, when it exists
     */
    @Override
    public Optional<AssessmentSessionEntity> lockById(UUID sessionId) {
        return sessions.findByIdForUpdate(sessionId);
    }

    /**
     * Saves a session that was changed and flushes, so the change is written before
     * any insert that depends on it (a replaced session frees the unique active slot).
     * @param session the session
     */
    @Override
    public void update(AssessmentSessionEntity session) {
        sessions.saveAndFlush(session);
    }
}
