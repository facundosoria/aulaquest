package ar.edu.utn.frc.tup.p4.assessment.contract;

import java.util.UUID;

/**
 * Checks that the consent a session accepted covers every event of a batch: the client events of the AI phases may only
 * arrive from a session whose accepted consent is version 6 or later.
 */
@FunctionalInterface
@SuppressWarnings({"PMD.CommentSize"})
public interface BatchConsentGate {

    /**
     * Rejects a batch that carries an event the accepted consent does not cover.
     *
     * @param sessionId the session that sent the batch
     * @param batch the batch, already verified
     * @throws IllegalArgumentException when an event needs a newer consent than the session accepted
     */
    void require(UUID sessionId, AssessmentBatch batch);

    /**
     * The oldest consent version that covers every event of a batch.
     *
     * @param batch the batch
     * @return the version, 1 when no event needs a consent
     */
    static int requiredVersion(AssessmentBatch batch) {
        return batch.events().stream().mapToInt(AssessmentClientEventCatalog::minimumConsentVersion).max().orElse(1);
    }
}
