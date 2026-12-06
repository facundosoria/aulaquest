package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEventSink;
import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;

/**
 * The activity record of the sessions (HU-11): every session event (CON-100) goes to
 * the SERVER stream of its session in {@code assessment_events}, chained like the rest
 * of the server-authored evidence, with source {@code SESSION_API}.
 *
 * <p>Events are appended after the change that caused them committed, so each append
 * runs in its own transaction ({@code REQUIRES_NEW}) and locks the session row, which
 * serializes the stream with the other writers. It is the adapter of every deployment
 * except the dev profile on H2, where the store does not exist and the in-memory mock
 * stands in ({@code app.assessment.mock.in-memory-events}).
 */
@Component
@ConditionalOnExpression("!(${app.assessment.mock.enabled:false} and ${app.assessment.mock.in-memory-events:true})")
@SuppressWarnings("PMD.CommentSize")
public final class JdbcSessionEventSink implements SessionEventSink {

    /** Producer of the session events (CON-001 {@code source}). */
    static final String SESSION_API = "SESSION_API";

    /** Writer of the SERVER stream. */
    private final JdbcServerEventAppender serverEvents;

    /** A new transaction per append, since appends run after the cause committed. */
    private final TransactionTemplate transactions;

    /** Server clock of the events. */
    private final Clock clock;

    /**
     * Creates the sink.
     * @param serverEventAppender writer of the SERVER stream
     * @param transactionManager transactions of the application datasource
     * @param timeSource server clock of the events
     */
    public JdbcSessionEventSink(JdbcServerEventAppender serverEventAppender,
            PlatformTransactionManager transactionManager, Clock timeSource) {
        this.serverEvents = serverEventAppender;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = timeSource;
    }

    @Override
    public void append(UUID sessionId, String type, Map<String, Object> payload) {
        ObjectNode body = toPayload(payload);
        transactions.executeWithoutResult(status -> {
            if (!serverEvents.lockSession(sessionId)) {
                throw new IllegalStateException("The session of the event is not stored");
            }
            serverEvents.append(sessionId, type, SESSION_API, body, clock.instant());
        });
    }

    /**
     * Durable: every event is committed to the PostgreSQL event store in its own
     * transaction, so it survives a restart.
     * @return always {@code true}
     */
    @Override
    public boolean isDurable() {
        return true;
    }

    /**
     * Turns the flat payload of a session event into JSON. Booleans and numbers keep
     * their type; ids, instants and enums are written as text; absent values are left out.
     * @param payload the payload
     * @return the JSON object
     */
    static ObjectNode toPayload(Map<String, Object> payload) {
        ObjectNode body = JsonNodeFactory.instance.objectNode();
        payload.forEach((key, value) -> {
            if (value instanceof Boolean flag) {
                body.put(key, flag);
            } else if (value instanceof Integer || value instanceof Long) {
                body.put(key, ((Number) value).longValue());
            } else if (value != null) {
                body.put(key, value.toString());
            }
        });
        return body;
    }
}
