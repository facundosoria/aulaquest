package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parsing of the {@code role} of a Cursos membership reply (US-7343 T01): exact, case-sensitive match after trimming,
 * and anything unrecognized is absent, which means "not a member".
 */
class MembershipRoleTest {

    @ParameterizedTest(name = "[{index}] ''{0}'' -> {1}")
    @CsvSource(value = {
            "STUDENT,              STUDENT",
            "PROFESSOR,            PROFESSOR",
            "PROFESSOR_READ_ONLY,  PROFESSOR_READ_ONLY",
            "GESTOR,               GESTOR",
            "' STUDENT ',          STUDENT",
            "'\tGESTOR',           GESTOR"
    }, ignoreLeadingAndTrailingWhitespace = true)
    @DisplayName("A known wire role, trimmed, parses to its constant")
    void fromWire_knownRole_isPresent(String wire, MembershipRole expected) {
        assertThat(MembershipRole.fromWire(wire)).contains(expected);
    }

    @ParameterizedTest(name = "[{index}] ''{0}'' -> absent")
    @CsvSource(value = {"professor", "Student", "ADMIN", "MS", "PROFESSOR_READONLY", "''", "'   '"},
            ignoreLeadingAndTrailingWhitespace = false)
    @DisplayName("An unknown, wrongly cased or blank wire role is absent")
    void fromWire_unknownRole_isAbsent(String wire) {
        assertThat(MembershipRole.fromWire(wire)).isEmpty();
    }

    @Test
    @DisplayName("A missing wire role is absent")
    void fromWire_null_isAbsent() {
        assertThat(MembershipRole.fromWire(null)).isEmpty();
    }

    @Test
    @DisplayName("Every constant parses from its own name")
    void everyConstant_parsesItsOwnName() {
        for (MembershipRole role : MembershipRole.values()) {
            assertThat(MembershipRole.fromWire(role.name())).as(role.name()).isEqualTo(Optional.of(role));
        }
    }
}
