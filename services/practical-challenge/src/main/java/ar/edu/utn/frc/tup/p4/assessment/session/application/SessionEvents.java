package ar.edu.utn.frc.tup.p4.assessment.session.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventTypes;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;

import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Map;
import java.util.UUID;

/**
 * Appends a session event once the transaction that caused it has committed, so
 * the record never shows something that was rolled back. A failure of the record
 * is logged and never thrown: the change is already committed.
 */
@Slf4j
@Component
public class SessionEvents {

    /** Where the session events go. */
    private final SessionEventSink sink;

    /** Counters of the sessions. */
    private final SessionMetrics metrics;

    /**
     * Creates the helper.
     * @param eventSink where the session events go
     * @param sessionMetrics counters of the sessions
     */
    public SessionEvents(SessionEventSink eventSink, SessionMetrics sessionMetrics) {
        this.sink = eventSink;
        this.metrics = sessionMetrics;
    }

    /**
     * Appends an event after the current transaction commits.
     * @param sessionId the session the event belongs to
     * @param type the event type
     * @param payload the event payload
     */
    public void appendAfterCommit(UUID sessionId, String type, Map<String, Object> payload) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                if (SessionEventTypes.SESSION_STATE_CHANGED.equals(type)) {
                    countLiveness(payload.get("to"));
                }
                append(sessionId, type, payload);
            }
        });
    }

    private void countLiveness(Object state) {
        if (SessionLiveness.ONLINE.name().equals(state)) {
            metrics.livenessChanged(SessionLiveness.ONLINE);
        } else if (SessionLiveness.OFFLINE.name().equals(state)) {
            metrics.livenessChanged(SessionLiveness.OFFLINE);
        }
    }

    /**
     * Appends an event right away, for a caller whose change is already committed.
     * The event is counted; a failure is logged and never thrown.
     * @param sessionId the session the event belongs to
     * @param type the event type
     * @param payload the event payload
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public void append(UUID sessionId, String type, Map<String, Object> payload) {
        try {
            sink.append(sessionId, type, payload);
            metrics.event(type);
        } catch (RuntimeException failure) {
            metrics.eventFailed();
            log.error("Event {} of session {} could not be appended: {}", type, sessionId,
                    failure.getClass().getSimpleName());
        }
    }
}
