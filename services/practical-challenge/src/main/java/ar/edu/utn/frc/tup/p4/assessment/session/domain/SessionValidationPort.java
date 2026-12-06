package ar.edu.utn.frc.tup.p4.assessment.session.domain;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentConsentEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Hot-path port of the session state (U25): validating a session from its token and
 * reading or updating the session rows. The first implementation runs in process on
 * the Postgres store; a shared store is introduced only when a second replica exists.
 * Session rows are not evidence, so they may live in that store, unlike the event
 * stream of the ingestion module, which is never cached.
 */
@SuppressWarnings("PMD.CommentSize")
public interface SessionValidationPort {

    /**
     * Finds a session and locks its row until the end of the transaction.
     * @param sessionId the session
     * @return the session, when it exists
     */
    Optional<AssessmentSessionEntity> lockById(UUID sessionId);

    /**
     * Finds a session by its id.
     * @param sessionId the session
     * @return the session, when it exists
     */
    Optional<AssessmentSessionEntity> findById(UUID sessionId);

    /**
     * Finds the active session of an attempt and locks its row.
     * @param attemptId the attempt
     * @return the active session, when there is one
     */
    Optional<AssessmentSessionEntity> lockActive(String attemptId);

    /**
     * Finds the active session of an attempt without locking its row.
     * @param attemptId the attempt
     * @return the active session, when there is one
     */
    Optional<AssessmentSessionEntity> activeOf(String attemptId);

    /**
     * Finds the newest session of an attempt, whatever its state.
     * @param attemptId the attempt
     * @return the newest session, when there is one
     */
    Optional<AssessmentSessionEntity> latestOf(String attemptId);

    /**
     * Gives the ids of the active sessions that are online but silent since a moment.
     * @param threshold the latest last-signal time that counts as silence
     * @return the ids
     */
    List<UUID> silentIds(Instant threshold);

    /**
     * Gives the ids of the active sessions.
     * @return the ids
     */
    List<UUID> activeIds();

    /**
     * Records a consent.
     * @param consent the consent
     */
    void saveConsent(AssessmentConsentEntity consent);

    /**
     * Saves a new session and flushes, so a violation of the one-active-session rule
     * surfaces here and not at commit.
     * @param session the session
     * @return the saved session
     */
    AssessmentSessionEntity save(AssessmentSessionEntity session);

    /**
     * Saves a session that was changed and flushes, so the change is written before
     * any insert that depends on it.
     * @param session the session
     */
    void update(AssessmentSessionEntity session);
}
