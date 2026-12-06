package ar.edu.utn.frc.tup.p4.assessment.gap.application;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Builds CLIENT events with valid CON-002 hashes for gap reconciliation tests. */
public final class EventChainFixture {

    private static final String PLACEHOLDER_HASH = "f".repeat(64);

    private EventChainFixture() {
    }

    /**
     * Builds an intact chain of events.
     *
     * @param sessionId owning session
     * @param fromSeq first seq
     * @param toSeq last seq
     * @param prevHash hash of the event before {@code fromSeq}
     * @return the events, each linked to the previous one
     */
    public static List<ClientEventEnvelope> chain(UUID sessionId, long fromSeq, long toSeq, String prevHash) {
        List<ClientEventEnvelope> events = new ArrayList<>();
        String previous = prevHash;
        for (long seq = fromSeq; seq <= toSeq; seq++) {
            ClientEventEnvelope event = event(sessionId, seq, previous);
            events.add(event);
            previous = event.hash();
        }
        return events;
    }

    /**
     * Builds one event with valid payload and event hashes.
     *
     * @param sessionId owning session
     * @param seq client seq
     * @param prevHash hash of the previous event
     * @return the event
     */
    public static ClientEventEnvelope event(UUID sessionId, long seq, String prevHash) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode().put("intervalSec", 20).put("bufferedEvents", seq);
        ClientEventEnvelope unhashed = new ClientEventEnvelope(UUID.randomUUID(), sessionId, AssessmentStream.CLIENT,
                seq, "2026-10-05T12:00:00.000Z", "HEARTBEAT", 1, payload,
                AssessmentEventHasher.payloadHash(payload), prevHash, PLACEHOLDER_HASH, AssessmentEventSource.AGENT);
        return withHash(unhashed, AssessmentEventHasher.eventHash(unhashed));
    }

    /**
     * Copies an event with another payload but its original hashes, as a tampered event would be.
     *
     * @param event original event
     * @return the altered copy
     */
    public static ClientEventEnvelope withAlteredPayload(ClientEventEnvelope event) {
        return new ClientEventEnvelope(event.eventId(), event.sessionId(), event.stream(), event.seq(),
                event.clientTs(), event.type(), event.typeVersion(),
                JsonNodeFactory.instance.objectNode().put("intervalSec", 20).put("bufferedEvents", -1), event.payloadHash(), event.prevHash(),
                event.hash(), event.source());
    }

    private static ClientEventEnvelope withHash(ClientEventEnvelope event, String hash) {
        return new ClientEventEnvelope(event.eventId(), event.sessionId(), event.stream(), event.seq(),
                event.clientTs(), event.type(), event.typeVersion(), event.payload(), event.payloadHash(),
                event.prevHash(), hash, event.source());
    }
}
