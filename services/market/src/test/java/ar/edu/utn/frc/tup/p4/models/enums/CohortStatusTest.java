package ar.edu.utn.frc.tup.p4.models.enums;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parsing of the {@code cohort_status} of a Cursos membership reply (US-7343 T01): exact, case-sensitive match after
 * trimming, and anything unrecognized is absent (denial), never a default status.
 */
class CohortStatusTest {

    @ParameterizedTest(name = "[{index}] ''{0}'' -> {1}")
    @CsvSource(value = {
            "DRAFT,       DRAFT",
            "ACTIVE,      ACTIVE",
            "ARCHIVED,    ARCHIVED",
            "' ACTIVE ',  ACTIVE",
            "'\tDRAFT',   DRAFT"
    }, ignoreLeadingAndTrailingWhitespace = true)
    @DisplayName("A known wire status, trimmed, parses to its constant")
    void fromWire_knownStatus_isPresent(String wire, CohortStatus expected) {
        assertThat(CohortStatus.fromWire(wire)).contains(expected);
    }

    @ParameterizedTest(name = "[{index}] ''{0}'' -> absent")
    @CsvSource(value = {"active", "Active", "CLOSED", "DELETED", "''", "'   '"},
            ignoreLeadingAndTrailingWhitespace = false)
    @DisplayName("An unknown, wrongly cased or blank wire status is absent")
    void fromWire_unknownStatus_isAbsent(String wire) {
        assertThat(CohortStatus.fromWire(wire)).isEmpty();
    }

    @Test
    @DisplayName("A missing wire status is absent")
    void fromWire_null_isAbsent() {
        assertThat(CohortStatus.fromWire(null)).isEmpty();
    }

    @Test
    @DisplayName("Every constant parses from its own name")
    void everyConstant_parsesItsOwnName() {
        for (CohortStatus status : CohortStatus.values()) {
            assertThat(CohortStatus.fromWire(status.name())).as(status.name()).isEqualTo(Optional.of(status));
        }
    }
}
