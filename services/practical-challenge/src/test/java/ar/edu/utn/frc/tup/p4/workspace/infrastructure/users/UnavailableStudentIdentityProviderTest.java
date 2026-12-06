package ar.edu.utn.frc.tup.p4.workspace.infrastructure.users;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UnavailableStudentIdentityProviderTest {

    @Test
    void failsClosedWithoutFabricatingAStudentIdentity() {
        assertThatThrownBy(() -> new UnavailableStudentIdentityProvider().studentIdentityFor("student-id"))
                .isInstanceOf(StudentIdentityUnavailableException.class)
                .hasMessageContaining("Users service read contract is pending");
    }
}
