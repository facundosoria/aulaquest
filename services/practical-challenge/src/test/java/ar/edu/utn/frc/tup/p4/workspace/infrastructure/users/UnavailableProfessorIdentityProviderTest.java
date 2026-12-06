package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UnavailableProfessorIdentityProviderTest {

    @Test
    void failsClosedWithoutFabricatingAProfessorIdentity() {
        assertThatThrownBy(() -> new UnavailableProfessorIdentityProvider().professorIdentityFor("professor-1"))
                .isInstanceOf(ProfessorIdentityUnavailableException.class)
                .hasMessageContaining("not configured");
    }
}
