package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockProfessorIdentityProviderTest {

    private final MockProfessorIdentityProvider provider = new MockProfessorIdentityProvider();

    @Test
    void returnsTheExplicitDemoIdentityForAnyProfessor() {
        assertThat(provider.professorIdentityFor("professor-1"))
                .isEqualTo(new ProfessorIdentity("demo-professor", "demo.professor@example.invalid"));
        assertThat(provider.professorIdentityFor("professor-2"))
                .isEqualTo(new ProfessorIdentity("demo-professor", "demo.professor@example.invalid"));
    }

    @Test
    void doesNotDeriveTheLoginFromTheProfessorIdHash() {
        ProfessorIdentity first = provider.professorIdentityFor("professor-1");
        ProfessorIdentity second = provider.professorIdentityFor("professor-1");

        assertThat(first.githubUsername()).doesNotStartWith("mock-");
        assertThat(first).isEqualTo(second);
    }

    @Test
    void refusesABlankProfessorId() {
        assertThatThrownBy(() -> provider.professorIdentityFor(null))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);
        assertThatThrownBy(() -> provider.professorIdentityFor("  "))
                .isInstanceOf(ProfessorIdentityUnavailableException.class);
    }
}
