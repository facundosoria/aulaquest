package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatch;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentBatchVerifier;
import ar.edu.utn.frc.tup.p4.assessment.contract.BatchVerificationVerdict;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;

import static org.assertj.core.api.Assertions.assertThat;

/** The signed-batch fixture must satisfy the real CON-202 verification before it is ingested. */
class AssessmentBatchFixturesTest {

    private String spki(DeviceKeyFixture key) {
        return key.spkiPublicKeyBase64();
    }

    @Test
    void buildsABatchThatPassesContractVerification() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        UUID sessionId = UUID.randomUUID();
        AssessmentBatch batch = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 1, 2,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());

        assertThat(AssessmentBatchVerifier.verify(batch, spki(key))).isEqualTo(BatchVerificationVerdict.VALID);
        assertThat(batch.events()).hasSize(2);
        assertThat(batch.events().get(0).prevHash()).isEqualTo(AssessmentBatchFixtures.genesisHash());
        assertThat(batch.events().get(1).prevHash()).isEqualTo(batch.events().get(0).hash());
    }

    @Test
    void buildsConsecutiveBatchesThatChainAcrossRanges() {
        DeviceKeyFixture key = new DeviceKeyFixture();
        UUID sessionId = UUID.randomUUID();
        AssessmentBatch first = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 1, 2,
                AssessmentBatchFixtures.genesisHash(), AssessmentBatchFixtures.genesisHash());
        AssessmentBatch second = AssessmentBatchFixtures.batch(key, sessionId, UUID.randomUUID(), 3, 4,
                AssessmentBatchFixtures.genesisHash(), first.events().get(1).hash());

        assertThat(AssessmentBatchVerifier.verify(first, spki(key))).isEqualTo(BatchVerificationVerdict.VALID);
        assertThat(AssessmentBatchVerifier.verify(second, spki(key))).isEqualTo(BatchVerificationVerdict.VALID);
        assertThat(second.events().get(0).prevHash()).isEqualTo(first.events().get(1).hash());
    }
}
