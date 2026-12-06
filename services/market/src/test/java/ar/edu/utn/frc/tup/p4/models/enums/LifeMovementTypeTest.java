package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LifeMovementTypeTest {

    @ParameterizedTest
    @EnumSource(value = LifeMovementType.class, names = {"UNRECOGNIZED"}, mode = EnumSource.Mode.EXCLUDE)
    @DisplayName("fromString resolves matching enum value case-insensitively")
    void fromString_shouldResolveMatchingValue(LifeMovementType type) {
        assertThat(LifeMovementType.fromString(type.name())).isEqualTo(type);
        assertThat(LifeMovementType.fromString(type.name().toLowerCase())).isEqualTo(type);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "UNKNOWN_TYPE", "INVALID_CODE"})
    @DisplayName("fromString falls back to UNRECOGNIZED for null, empty or unknown values")
    void fromString_shouldFallbackToUnrecognized(String input) {
        assertThat(LifeMovementType.fromString(input)).isEqualTo(LifeMovementType.UNRECOGNIZED);
    }

    @Test
    @DisplayName("All expected enum constants are defined")
    void allExpectedConstantsDefined() {
        assertThat(LifeMovementType.values()).containsExactlyInAnyOrder(
                LifeMovementType.CHALLENGE_RECOVERY_CREDIT,
                LifeMovementType.LIFE_PURCHASE_CREDIT,
                LifeMovementType.CHALLENGE_DEDUCT,
                LifeMovementType.LIFE_REVERSAL,
                LifeMovementType.INITIAL_CREDIT,
                LifeMovementType.UNRECOGNIZED
        );
    }
}
