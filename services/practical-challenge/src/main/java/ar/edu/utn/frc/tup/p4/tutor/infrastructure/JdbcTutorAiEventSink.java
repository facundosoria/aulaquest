package ar.edu.utn.frc.tup.p4.tutor.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.store.JdbcServerEventAppender;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.util.UUID;

/**
 * The attested record of the tutor exchanges (AIP-004, AIP-005): every AI event
 * (CON-106) goes to the SERVER stream of its assessment session in
 * {@code assessment_events}, chained like the rest of the server-authored evidence,
 * with source {@code AI_PROXY}.
 *
 * <p>Each append runs in its own transaction and locks the session row first, which
 * serializes the stream with the other writers. It is the adapter of every deployment
 * except the dev profile on H2, where the store does not exist and the in-memory mock
 * stands in ({@code app.assessment.mock.in-memory-events}).
 */
@Component
@ConditionalOnExpression("!(${app.assessment.mock.enabled:false} and ${app.assessment.mock.in-memory-events:true})")
@SuppressWarnings("PMD.CommentSize")
public final class JdbcTutorAiEventSink implements TutorAiEventSink {

    /** Producer of the AI events (CON-106 {@code source}). */
    static final String AI_PROXY = "AI_PROXY";

    /** Payload schema version of the events that never changed. */
    private static final int FIRST_TYPE_VERSION = 1;

    /** Writer of the SERVER stream. */
    private final JdbcServerEventAppender serverEvents;

    /** A new transaction per append. */
    private final TransactionTemplate transactions;

    /** Server clock of the events. */
    private final Clock clock;

    /**
     * Creates the sink.
     * @param serverEventAppender writer of the SERVER stream
     * @param transactionManager transactions of the application datasource
     * @param timeSource server clock of the events
     */
    public JdbcTutorAiEventSink(JdbcServerEventAppender serverEventAppender,
            PlatformTransactionManager transactionManager, Clock timeSource) {
        this.serverEvents = serverEventAppender;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = timeSource;
    }

    @Override
    public void append(UUID sessionId, String type, ObjectNode payload) {
        append(sessionId, type, FIRST_TYPE_VERSION, payload);
    }

    @Override
    public void append(UUID sessionId, String type, int typeVersion, ObjectNode payload) {
        transactions.executeWithoutResult(status -> {
            if (!serverEvents.lockSession(sessionId)) {
                throw new IllegalStateException("The session of the event is not stored");
            }
            serverEvents.append(sessionId, type, typeVersion, AI_PROXY, payload, clock.instant());
        });
    }
}
