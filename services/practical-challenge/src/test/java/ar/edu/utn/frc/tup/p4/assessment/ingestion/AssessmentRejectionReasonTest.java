package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** CON-108: every ingestion failure maps to exactly one BATCH_REJECTED reason code. */
class AssessmentRejectionReasonTest {

    @Test
    void mapsEveryFailureCategoryToItsReasonCode() {
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.MALFORMED)).isEqualTo(
                AssessmentRejectionReason.MALFORMED);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.BATCH_HASH_INVALID)).isEqualTo(
                AssessmentRejectionReason.MALFORMED);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.SIGNATURE_INVALID)).isEqualTo(
                AssessmentRejectionReason.SIGNATURE_INVALID);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.BATCH_TOO_LARGE)).isEqualTo(
                AssessmentRejectionReason.TOO_LARGE);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.REPLAY)).isEqualTo(
                AssessmentRejectionReason.REPLAY);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.CHAIN_BREAK)).isEqualTo(
                AssessmentRejectionReason.CHAIN_BREAK);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.SESSION_MISMATCH)).isEqualTo(
                AssessmentRejectionReason.SESSION_MISMATCH);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.DEVICE_KEY_MISMATCH)).isEqualTo(
                AssessmentRejectionReason.DEVICE_KEY_MISMATCH);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.SESSION_NOT_ACTIVE)).isEqualTo(
                AssessmentRejectionReason.SESSION_NOT_ACTIVE);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.IDEMPOTENCY_CONFLICT)).isEqualTo(
                AssessmentRejectionReason.IDEMPOTENCY_CONFLICT);
        assertThat(AssessmentRejectionReason.of(AssessmentIngestionFailure.EVENT_ID_CONFLICT)).isEqualTo(
                AssessmentRejectionReason.EVENT_ID_CONFLICT);
    }
}
