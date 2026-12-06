package ar.edu.utn.frc.tup.p4.tutor.infrastructure.mock;

import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Mock of the attested AI record (AIP-004, AIP-005): keeps the events in
 * memory, a bounded list per session and a bounded number of sessions, so it
 * can never grow without limit. The real record is
 * {@code JdbcTutorAiEventSink}; this one stands in only with the mocks on and
 * {@code app.assessment.mock.in-memory-events} true (the default), because
 * the dev profile runs on H2, where the PostgreSQL event store does not exist.
 */
@Component
@ConditionalOnExpression("${app.assessment.mock.enabled:false} and ${app.assessment.mock.in-memory-events:true}")
public final class InMemoryTutorAiEventSink implements TutorAiEventSink {

    /** Most events kept for one session; the oldest are dropped. */
    static final int MAX_EVENTS_PER_SESSION = 200;

    /** Most sessions kept; the least recently written are dropped. */
    static final int MAX_SESSIONS = 1000;

    /** Time source. */
    private final Clock clock;

    /** Events per session, oldest session first. */
    private final Map<UUID, Deque<RecordedEvent>> events = new LinkedHashMap<>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Deque<RecordedEvent>> eldest) {
            return size() > MAX_SESSIONS;
        }
    };

    /**
     * Creates the sink.
     * @param timeSource time source
     */
    public InMemoryTutorAiEventSink(Clock timeSource) {
        this.clock = timeSource;
    }

    @Override
    public synchronized void append(UUID sessionId, String type, ObjectNode payload) {
        Deque<RecordedEvent> session = events.computeIfAbsent(sessionId, id -> new ArrayDeque<>());
        if (session.size() >= MAX_EVENTS_PER_SESSION) {
            session.removeFirst();
        }
        session.addLast(new RecordedEvent(type, payload, clock.instant()));
    }

    /**
     * Gives the events of a session, oldest first.
     * @param sessionId the session
     * @return a copy of its events, empty when there are none
     */
    public synchronized List<RecordedEvent> eventsOf(UUID sessionId) {
        Deque<RecordedEvent> session = events.get(sessionId);
        return session == null ? List.of() : List.copyOf(session);
    }

    /**
     * An event as it was appended.
     *
     * @param type the event type
     * @param payload the CON-106 payload
     * @param at the moment it was appended
     */
    public record RecordedEvent(String type, ObjectNode payload, Instant at) {
    }
}
