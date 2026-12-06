package ar.edu.utn.frc.tup.p4.community.shared.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Global roles of {@link UserIdentity} that skip the cohort membership check (ARQUITECTURA.md §6.1, issue #20).
 */
class UserIdentityTest {

    private static final UUID USER_ID = UUID.randomUUID();

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "GESTOR"})
    @DisplayName("ADMIN y GESTOR globales omiten la consulta de membresia de la cohorte")
    void platformRolesBypassCohortMembership(final String role) {
        assertThat(new UserIdentity(USER_ID, Set.of(role)).bypassesCohortMembership()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"PROFESSOR", "PROFESSOR_READ_ONLY", "STUDENT"})
    @DisplayName("PROFESSOR y PROFESSOR_READ_ONLY son roles de la cohorte: no omiten la membresia")
    void cohortRolesDoNotBypassCohortMembership(final String role) {
        assertThat(new UserIdentity(USER_ID, Set.of(role)).bypassesCohortMembership()).isFalse();
    }

    @Test
    @DisplayName("Sin roles no omite la membresia")
    void identityWithoutRolesDoesNotBypassCohortMembership() {
        assertThat(new UserIdentity(USER_ID, null).bypassesCohortMembership()).isFalse();
    }
}
