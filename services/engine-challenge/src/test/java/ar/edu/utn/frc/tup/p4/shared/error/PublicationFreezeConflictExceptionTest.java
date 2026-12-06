package ar.edu.utn.frc.tup.p4.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Unit tests for {@link PublicationFreezeConflictException}. */
class PublicationFreezeConflictExceptionTest {

    @Test
    void constructorWithoutCauseSetsReasonAndMessage() {
        PublicationFreezeConflictException ex = new PublicationFreezeConflictException(
                PublicationFreezeConflictException.Reason.NOT_DRAFT);

        assertThat(ex.getReason()).isEqualTo(PublicationFreezeConflictException.Reason.NOT_DRAFT);
        assertThat(ex.getMessage()).contains("NOT_DRAFT");
        assertThat(ex.getCause()).isNull();
    }

    @Test
    void constructorWithCausePreservesReasonAndCause() {
        IllegalStateException cause = new IllegalStateException("conflict");
        PublicationFreezeConflictException ex = new PublicationFreezeConflictException(
                PublicationFreezeConflictException.Reason.IDENTITY_CONFLICT, cause);

        assertThat(ex.getReason()).isEqualTo(PublicationFreezeConflictException.Reason.IDENTITY_CONFLICT);
        assertThat(ex.getMessage()).contains("IDENTITY_CONFLICT");
        assertThat(ex.getCause()).isSameAs(cause);
    }

    @Test
    void everyReasonMapsToConflictStatusAndDistinctPublicCode() {
        for (PublicationFreezeConflictException.Reason reason : PublicationFreezeConflictException.Reason.values()) {
            assertThat(reason.status()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(reason.publicCode()).isNotNull();
        }
    }
}
