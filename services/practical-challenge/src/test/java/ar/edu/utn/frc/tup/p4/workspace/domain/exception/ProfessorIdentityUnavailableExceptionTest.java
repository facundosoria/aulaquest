package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProfessorIdentityUnavailableExceptionTest {

    @Test
    void carriesTheSafeMessageWithoutACause() {
        ProfessorIdentityUnavailableException exception =
                new ProfessorIdentityUnavailableException("The Users professor identity is unavailable");

        assertThat(exception).isInstanceOf(WorkspaceException.class);
        assertThat(exception).hasNoCause();
        assertThat(exception).hasMessage("The Users professor identity is unavailable");
    }

    @Test
    void keepsTheInternalTransportCauseForDiagnostics() {
        IllegalStateException cause = new IllegalStateException("transport");

        ProfessorIdentityUnavailableException exception =
                new ProfessorIdentityUnavailableException("The Users professor identity is unavailable", cause);

        assertThat(exception).hasCause(cause);
        assertThat(exception.getMessage()).doesNotContain("transport");
    }
}
