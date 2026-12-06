package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InvalidRepositoryNameExceptionTest {

    @Test
    void isAWorkspaceExceptionWithTheSafeDetail() {
        InvalidRepositoryNameException exception =
                new InvalidRepositoryNameException("The title has no usable characters");

        assertThat(exception).isInstanceOf(WorkspaceException.class);
        assertThat(exception).hasMessage("The title has no usable characters");
    }
}
