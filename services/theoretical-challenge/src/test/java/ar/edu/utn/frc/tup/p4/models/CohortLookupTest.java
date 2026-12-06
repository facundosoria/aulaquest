package ar.edu.utn.frc.tup.p4.models;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Issue #169: el resultado de consultar a Cursos solo trae pertenencia cuando el usuario es miembro.
 */
class CohortLookupTest {

    private static final CohortMembership PROFESSOR =
            new CohortMembership(UUID.fromString("7d1f2a3b-4c5d-4e6f-8a9b-0c1d2e3f4a5b"), CohortRole.PROFESSOR, true, true);

    @Test
    @DisplayName("#169: un miembro sin pertenencia no se puede armar")
    void memberRequiresItsMembership() {
        assertThrows(IllegalArgumentException.class, () -> new CohortLookup(CohortLookup.Outcome.MEMBER, null));
        assertThrows(NullPointerException.class, () -> CohortLookup.member(null));
    }

    @Test
    @DisplayName("#169: una cohorte inexistente o un no miembro no llevan pertenencia")
    void nonMembersCarryNoMembership() {
        assertThrows(IllegalArgumentException.class, () -> new CohortLookup(CohortLookup.Outcome.MISSING, PROFESSOR));
        assertThrows(IllegalArgumentException.class, () -> new CohortLookup(CohortLookup.Outcome.OUTSIDER, PROFESSOR));
    }

    @Test
    @DisplayName("#169: el resultado siempre dice que paso")
    void outcomeIsRequired() {
        assertThrows(NullPointerException.class, () -> new CohortLookup(null, null));
    }
}
