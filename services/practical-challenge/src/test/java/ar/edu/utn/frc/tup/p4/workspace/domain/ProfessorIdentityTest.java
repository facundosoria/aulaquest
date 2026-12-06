package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProfessorIdentityTest {

    @Test
    void normalizesTheLoginAndKeepsTheVerifiedEmail() {
        ProfessorIdentity identity = new ProfessorIdentity("  Profesor-1 ", " professor@example.edu ");

        assertThat(identity.githubUsername()).isEqualTo("profesor-1");
        assertThat(identity.authorEmail()).isEqualTo("professor@example.edu");
    }

    @Test
    void acceptsTheLongestGitHubLogin() {
        String login = "a".repeat(39);

        assertThat(new ProfessorIdentity(login, "professor@example.edu").githubUsername()).isEqualTo(login);
    }

    @Test
    void acceptsALoginWithInnerHyphens() {
        assertThat(new ProfessorIdentity("pro-fe-ssor", "professor@example.edu").githubUsername())
                .isEqualTo("pro-fe-ssor");
    }

    @Test
    void rejectsAnAbsentOrInvalidGitHubLogin() {
        assertThatThrownBy(() -> new ProfessorIdentity(null, "professor@example.edu"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("  ", "professor@example.edu"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("-professor", "professor@example.edu"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("professor-", "professor@example.edu"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("pro--fessor", "professor@example.edu"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("a".repeat(40), "professor@example.edu"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("professor_1", "professor@example.edu"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
    }

    @Test
    void rejectsAnAbsentOrIncompleteAuthorEmail() {
        assertThatThrownBy(() -> new ProfessorIdentity("professor", null))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("professor", "  "))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("professor", "professor"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("professor", "professor@example"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
        assertThatThrownBy(() -> new ProfessorIdentity("professor", "professor @example.edu"))
                .isInstanceOf(ProfessorGitNotConfiguredException.class);
    }
}
