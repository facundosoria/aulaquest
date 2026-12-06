package ar.edu.utn.frc.tup.p4.shared.error;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class PracticalAuthoringEligibilityExceptionTest {

    @Test
    void gitNotConfiguredIsAConfirmed422WithoutCause() {
        PracticalAuthoringEligibilityException exception =
                PracticalAuthoringEligibilityException.gitNotConfigured();

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(exception.getCode()).isEqualTo("PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED");
        assertThat(exception.getCause()).isNull();
        assertThat(exception.getMessage()).doesNotContain("@");
    }

    @Test
    void unavailableIsASanitized503ThatPreservesItsCause() {
        IllegalStateException cause = new IllegalStateException("upstream-secret@example.com");

        PracticalAuthoringEligibilityException exception =
                PracticalAuthoringEligibilityException.unavailable(cause);

        assertThat(exception.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(exception.getCode()).isEqualTo("PRACTICAL_AUTHORING_ELIGIBILITY_UNAVAILABLE");
        assertThat(exception.getCause()).isSameAs(cause);
        assertThat(exception.getMessage()).doesNotContain("upstream-secret");
    }
}
