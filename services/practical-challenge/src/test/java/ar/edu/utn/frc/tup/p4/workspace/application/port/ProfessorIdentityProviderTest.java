package ar.edu.utn.frc.tup.p4.workspace.application.port;

import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfessorIdentityProviderTest {

    @Test
    void resolvesAFreshIdentityPerProfessorId() {
        ProfessorIdentityProvider provider = professorId ->
                new ProfessorIdentity("professor-" + professorId, professorId + "@example.edu");

        assertThat(provider.professorIdentityFor("1").githubUsername()).isEqualTo("professor-1");
        assertThat(provider.professorIdentityFor("1").authorEmail()).isEqualTo("1@example.edu");
    }

    @Test
    void letsTheAdapterClassifyAMissingIdentity() {
        ProfessorIdentityProvider provider = professorId -> {
            throw new ProfessorGitNotConfiguredException();
        };

        assertThatThrownBy(() -> provider.professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
    }
}
