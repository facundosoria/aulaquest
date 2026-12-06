package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatchHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventSource;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Builds validly signed CON-202 batches for the ingestion tests. */
public final class AssessmentBatchFixtures {

    /** UTC millisecond timestamp accepted by the contract. */
    private static final String CLIENT_TS = "2026-10-05T12:00:00.000Z";

    /** Placeholder digest replaced by the real hash after the batch is assembled. */
    private static final String PLACEHOLDER_HASH = "0".repeat(64);

    private AssessmentBatchFixtures() {
    }

    /** @return the CON-002 genesis hash of a new client stream */
    public static String genesisHash() {
        return AssessmentEventHasher.genesisHash();
    }

    /**
     * Builds a valid client event chain.
     *
     * @param sessionId owning session
     * @param fromSeq first sequence
     * @param toSeq last sequence
     * @param prevHash hash of the event before {@code fromSeq}
     * @return the events, each linked to the previous one
     */
    public static List<ClientEventEnvelope> chain(UUID sessionId, long fromSeq, long toSeq, String prevHash) {
        return chain(sessionId, fromSeq, toSeq, prevHash, null);
    }

    private static List<ClientEventEnvelope> chain(UUID sessionId, long fromSeq, long toSeq, String prevHash,
            UUID firstEventId) {
        List<ClientEventEnvelope> events = new ArrayList<>();
        String previous = prevHash;
        for (long seq = fromSeq; seq <= toSeq; seq++) {
            UUID eventId = seq == fromSeq && firstEventId != null ? firstEventId : UUID.randomUUID();
            ClientEventEnvelope event = event(sessionId, seq, previous, eventId);
            events.add(event);
            previous = event.hash();
        }
        return events;
    }

    /**
     * Builds one catalog-valid HEARTBEAT event.
     *
     * @param sessionId owning session
     * @param seq client sequence
     * @param prevHash hash of the previous event
     * @return the event with its computed hash
     */
    public static ClientEventEnvelope event(UUID sessionId, long seq, String prevHash) {
        return event(sessionId, seq, prevHash, UUID.randomUUID());
    }

    private static ClientEventEnvelope event(UUID sessionId, long seq, String prevHash, UUID eventId) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.put("intervalSec", 20);
        payload.put("bufferedEvents", 0);
        ClientEventEnvelope unhashed = new ClientEventEnvelope(eventId, sessionId,
                AssessmentStream.CLIENT, seq, CLIENT_TS, "HEARTBEAT", 1, payload,
                AssessmentEventHasher.payloadHash(payload), prevHash, PLACEHOLDER_HASH,
                AssessmentEventSource.AGENT);
        return withHash(unhashed, AssessmentEventHasher.eventHash(unhashed));
    }

    /**
     * Builds a batch over the given range, signed with the device key.
     *
     * @param key device key pair that signs the batch digest
     * @param sessionId owning session and registered key
     * @param batchId idempotency batch id
     * @param firstSeq first sequence of the batch
     * @param lastSeq last sequence of the batch
     * @param prevReceiptHash previous acknowledged server receipt hash
     * @param prevHash hash of the client event before {@code firstSeq}
     * @return the signed batch
     */
    public static AssessmentBatch batch(DeviceKeyFixture key, UUID sessionId, UUID batchId, long firstSeq,
            long lastSeq, String prevReceiptHash, String prevHash) {
        return batch(key, sessionId, batchId, firstSeq, lastSeq, prevReceiptHash, prevHash, null);
    }

    /**
     * Builds a batch over the given range with a fixed first event id.
     *
     * @param key device key pair that signs the batch digest
     * @param sessionId owning session and registered key
     * @param batchId idempotency batch id
     * @param firstSeq first sequence of the batch
     * @param lastSeq last sequence of the batch
     * @param prevReceiptHash previous acknowledged server receipt hash
     * @param prevHash hash of the client event before {@code firstSeq}
     * @param firstEventId event id of the first event, or {@code null} to generate one
     * @return the signed batch
     */
    public static AssessmentBatch batch(DeviceKeyFixture key, UUID sessionId, UUID batchId, long firstSeq,
            long lastSeq, String prevReceiptHash, String prevHash, UUID firstEventId) {
        List<ClientEventEnvelope> events = chain(sessionId, firstSeq, lastSeq, prevHash, firstEventId);
        AssessmentBatch unsigned = new AssessmentBatch(batchId, sessionId, AssessmentStream.CLIENT,
                firstSeq, lastSeq, events, null, prevReceiptHash, CLIENT_TS, key.keyId(),
                PLACEHOLDER_HASH, "placeholder-signature");
        String batchHash = AssessmentBatchHasher.computeBatchHash(unsigned);
        String signature = key.signRaw(HexFormat.of().parseHex(batchHash));
        return new AssessmentBatch(batchId, sessionId, AssessmentStream.CLIENT, firstSeq, lastSeq, events,
                null, prevReceiptHash, CLIENT_TS, key.keyId(), batchHash, signature);
    }

    private static ClientEventEnvelope withHash(ClientEventEnvelope event, String hash) {
        return new ClientEventEnvelope(event.eventId(), event.sessionId(), event.stream(), event.seq(),
                event.clientTs(), event.type(), event.typeVersion(), event.payload(), event.payloadHash(),
                event.prevHash(), hash, event.source());
    }
}
