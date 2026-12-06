package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitEvidencePort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.RefUpdate;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventSink;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Records the Git activity through the session event sink (GIT-008, CON-105). The
 * sink is the shared evidence port; the proxy never invents a private store for
 * it. Until a durable adapter (EVS-010) backs the sink, {@link #isDurable()}
 * reports false and the proxy refuses before any upstream request, so an
 * accepted push can never be dropped. Payloads carry refs and shas only, never a
 * token or a challenge.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class SessionEventGitEvidenceAdapter implements GitEvidencePort {

    /** CON-105 type of a served fetch. */
    private static final String GIT_FETCH = "GIT_FETCH";

    /** CON-105 type of an accepted push. */
    private static final String GIT_PUSH_ACCEPTED = "GIT_PUSH_ACCEPTED";

    /** CON-105 type of a rejected push. */
    private static final String GIT_PUSH_REJECTED = "GIT_PUSH_REJECTED";

    /** The session event sink. */
    private final SessionEventSink sink;

    /**
     * Creates the adapter.
     * @param eventSink the session event sink
     */
    public SessionEventGitEvidenceAdapter(SessionEventSink eventSink) {
        this.sink = eventSink;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean isDurable() {
        return sink.isDurable();
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void recordFetch(UUID sessionId) {
        sink.append(sessionId, GIT_FETCH, Map.of());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void recordPushAccepted(UUID sessionId, List<RefUpdate> updates, String clientTrigger, long packBytes) {
        for (RefUpdate update : updates) {
            sink.append(sessionId, GIT_PUSH_ACCEPTED, acceptedPayload(update, clientTrigger, packBytes));
        }
    }

    /** This legacy sink cannot reconcile an indeterminate external operation. */
    @Override
    public void recordPushIndeterminate(UUID sessionId, List<RefUpdate> updates, String reasonCode) {
        throw new IllegalStateException("The session event sink cannot reconcile indeterminate Git evidence");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void recordPushRejected(UUID sessionId, String reasonCode) {
        sink.append(sessionId, GIT_PUSH_REJECTED, Map.of("reasonCode", reasonCode));
    }

    private static Map<String, Object> acceptedPayload(RefUpdate update, String clientTrigger, long packBytes) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ref", update.refName());
        payload.put("oldSha", update.oldSha());
        payload.put("newSha", update.newSha());
        payload.put("kind", update.kind().name());
        payload.put("packBytes", packBytes);
        if (clientTrigger != null && !clientTrigger.isBlank()) {
            payload.put("clientTrigger", clientTrigger);
        }
        return payload;
    }
}
