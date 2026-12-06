package ar.edu.utn.frc.tup.p4.assessment.git.domain;

import java.util.List;
import java.util.UUID;

/**
 * Records the Git activity as ATTESTED evidence (GIT-008, CON-105). It is written
 * from the proxy's own observation of the stream, never from client claims. The
 * rejection of a transport is limited to authentication, state and limits
 * (GIT-022), so {@link #isDurable()} is how the proxy keeps a successful upstream
 * operation from outliving its evidence: when the backend cannot guarantee the
 * record, the proxy refuses before any upstream request instead of dropping it.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GitEvidencePort {

    /**
     * Whether the evidence backend records durably and can reconcile a write that
     * races work an external system already accepted. When false the proxy MUST
     * refuse the request before contacting upstream: there is no durable evidence
     * backend (EVS-010) and no staging/reconciliation path yet, so an accepted
     * push would be lost.
     * @return true only for a durable, reconciling backend
     */
    boolean isDurable();

    /**
     * Whether the proxy may serve this session: the backend is durable and the session has no
     * unresolved acceptance state. Another session's stuck receipt never closes this gate.
     * @param sessionId the session of the request
     * @return true when the request may reach upstream
     */
    default boolean isDurable(UUID sessionId) {
        return isDurable();
    }

    /**
     * Records that a fetch or clone was served.
     * @param sessionId the session that fetched
     */
    void recordFetch(UUID sessionId);

    /**
     * Records an accepted push for every ref it updated.
     * @param sessionId the session that pushed
     * @param updates the ref updates observed in the push commands
     * @param clientTrigger the value declared by the client, or null
     * @param packBytes actual bytes of the uploaded pack, excluding protocol commands
     */
    void recordPushAccepted(UUID sessionId, List<RefUpdate> updates, String clientTrigger, long packBytes);

    /**
     * Records that upstream may have accepted a push whose report-status could not
     * be proven.
     * @param sessionId the session that pushed
     * @param updates ref updates declared by the request
     * @param reasonCode safe machine-readable reason
     */
    void recordPushIndeterminate(UUID sessionId, List<RefUpdate> updates, String reasonCode);

    /**
     * Records a push the proxy refused for a transport reason.
     * @param sessionId the session that pushed
     * @param reasonCode the reason code (GIT-015, GIT-016)
     */
    void recordPushRejected(UUID sessionId, String reasonCode);
}
