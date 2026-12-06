package ar.edu.utn.frc.tup.p4.assessment.contract;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Builds the CON-202 batch hash over JCS bytes after checking the event sequence. */
@SuppressWarnings("PMD.CommentSize")
public final class AssessmentBatchHasher {

    private AssessmentBatchHasher() {
    }

    /**
     * Computes the batch hash from its contract-defined hash inputs with the default limits.
     *
     * @param batch batch to hash
     * @return lowercase SHA-256 digest of the canonical batch hash object
     */
    public static String computeBatchHash(AssessmentBatch batch) {
        return computeBatchHash(batch, AssessmentLimits.defaults());
    }

    /**
     * Computes the batch hash from its contract-defined hash inputs.
     *
     * @param batch batch to hash
     * @param limits configured size bounds applied before hashing
     * @return lowercase SHA-256 digest of the canonical batch hash object
     */
    public static String computeBatchHash(AssessmentBatch batch, AssessmentLimits limits) {
        AssessmentBatchValidator.validate(batch, limits);
        ObjectNode hashInput = JsonNodeFactory.instance.objectNode();
        hashInput.put("sessionId", batch.sessionId().toString());
        hashInput.put("batchId", batch.batchId().toString());
        ArrayNode eventHashes = hashInput.putArray("eventHashes");
        for (ClientEventEnvelope event : batch.events()) {
            eventHashes.add(event.hash());
        }
        if (batch.treeHash() != null) {
            hashInput.put("treeHash", batch.treeHash());
        }
        hashInput.put("prevReceiptHash", batch.prevReceiptHash());
        return AssessmentEventHasher.sha256Canonical(hashInput);
    }

}
