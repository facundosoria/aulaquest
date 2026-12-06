package ar.edu.utn.frc.tup.p4.dtos.llm;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("LlmPoolDto.packagesFor: packages left in a pool")
class LlmPoolDtoTest {

    private static LlmPoolDto pool(String state, Long available, Long restricted, Integer packages) {
        return new LlmPoolDto("b8-candidate-1", UUID.randomUUID(), state, 1L, "CREDITS_V1", 1000L, available,
                0L, restricted, 0L, null, packages, null, null);
    }

    @Test
    @DisplayName("A pool read (no package_* fields) is computed from the reservable credits")
    void computesFromAvailableCredits() {
        assertThat(pool("OPEN", 1050L, 0L, null).packagesFor(100)).isEqualTo(10);
    }

    @Test
    @DisplayName("The link response's packages_available wins")
    void usesPackagesAvailableWhenSent() {
        assertThat(pool("OPEN", 1050L, 0L, 3).packagesFor(100)).isEqualTo(3);
    }

    @Test
    @DisplayName("A pool that is not OPEN or has restricted credits sells nothing")
    void sellsNothingWhenClosingOrRestricted() {
        assertThat(pool("CLOSING", 1050L, 0L, null).packagesFor(100)).isZero();
        assertThat(pool("OPEN", 1050L, 10L, null).packagesFor(100)).isZero();
    }

    @Test
    @DisplayName("Unknown when the pool or the offer does not say")
    void unknownWithoutData() {
        assertThat(pool("OPEN", null, 0L, null).packagesFor(100)).isNull();
        assertThat(pool("OPEN", 1050L, 0L, null).packagesFor(null)).isNull();
        assertThat(pool("OPEN", 1050L, 0L, null).packagesFor(0)).isNull();
    }
}
