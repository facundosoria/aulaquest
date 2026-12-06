package ar.edu.utn.frc.tup.p4.attempts.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PracticalProvisioningPropertiesTest {

    @Test
    @DisplayName("should initialize retry bounds with configured values")
    void shouldInitializeRetryBoundsWithConfiguredValues() {
        PracticalProvisioningProperties properties = new PracticalProvisioningProperties(5, 1000, 72);

        assertThat(properties.getMaxAttempts()).isEqualTo(5);
        assertThat(properties.getRetryDelayMs()).isEqualTo(1000);
        assertThat(properties.getWorkspaceDeadlineHours()).isEqualTo(72);
    }

    @Test
    @DisplayName("should enforce minimum bound of 1 for maxAttempts and 0 for retryDelayMs")
    void shouldEnforceMinimumBounds() {
        PracticalProvisioningProperties properties = new PracticalProvisioningProperties(0, -100, 0);

        assertThat(properties.getMaxAttempts()).isEqualTo(1);
        assertThat(properties.getRetryDelayMs()).isZero();
        assertThat(properties.getWorkspaceDeadlineHours()).isEqualTo(1);
    }
}
