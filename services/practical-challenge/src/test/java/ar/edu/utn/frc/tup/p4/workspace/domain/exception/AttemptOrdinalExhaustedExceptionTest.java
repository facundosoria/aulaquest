package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AttemptOrdinalExhaustedExceptionTest {

    @Test
    void remainsAConflictOfTheWorkspaceModule() {
        AttemptOrdinalExhaustedException exception =
                new AttemptOrdinalExhaustedException("No attempt ordinal is available");

        assertThat(exception).isInstanceOf(RepositoryConflictException.class);
        assertThat(exception).isInstanceOf(WorkspaceException.class);
        assertThat(exception).hasMessage("No attempt ordinal is available");
    }
}
