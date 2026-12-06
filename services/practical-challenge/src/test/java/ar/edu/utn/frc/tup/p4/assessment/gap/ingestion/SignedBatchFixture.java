package ar.edu.utn.frc.tup.p4.assessment.gap.ingestion;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatchHasher;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentStream;
import ar.edu.utn.frc.tup.p4.assessment.contract.ClientEventEnvelope;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

/** Builds CON-202 batches with a valid batch hash and a real device signature. */
final class SignedBatchFixture {

    private final DeviceKeyFixture device;
    private final UUID sessionId;

    SignedBatchFixture(DeviceKeyFixture deviceKey, UUID session) {
        this.device = deviceKey;
        this.sessionId = session;
    }

    /**
     * Builds a signed batch.
     *
     * @param events the batch events, ascending and not empty
     * @param prevReceiptHash receipt hash the client echoes
     * @return the batch
     */
    AssessmentBatch batch(List<ClientEventEnvelope> events, String prevReceiptHash) {
        UUID batchId = UUID.randomUUID();
        long firstSeq = events.get(0).seq();
        long lastSeq = events.get(events.size() - 1).seq();
        String sentAt = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
        AssessmentBatch draft = new AssessmentBatch(batchId, sessionId, AssessmentStream.CLIENT, firstSeq, lastSeq,
                events, null, prevReceiptHash, sentAt, device.keyId(), "0".repeat(64), "draft");
        String batchHash = AssessmentBatchHasher.computeBatchHash(draft);
        return new AssessmentBatch(batchId, sessionId, AssessmentStream.CLIENT, firstSeq, lastSeq, events, null,
                prevReceiptHash, sentAt, device.keyId(), batchHash, device.signDigest(batchHash));
    }
}
