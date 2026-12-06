package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ProfessorGitNotConfiguredExceptionTest {

    @Test
    void carriesTheBusinessPrerequisiteMessageWithoutIdentityData() {
        ProfessorGitNotConfiguredException exception = new ProfessorGitNotConfiguredException();

        assertThat(exception).isInstanceOf(WorkspaceException.class);
        assertThat(exception).hasMessage("The professor has no Git account configured for authoring");
        assertThat(exception.getMessage()).doesNotContain("@");
    }
}
