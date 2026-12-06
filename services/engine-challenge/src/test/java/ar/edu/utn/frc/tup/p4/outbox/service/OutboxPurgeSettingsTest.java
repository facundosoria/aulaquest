package ar.edu.utn.frc.tup.p4.outbox.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests covering constants, components and defaults in {@link OutboxPurgeSettings}.
 */
class OutboxPurgeSettingsTest {

    @Test
    @DisplayName("OutboxPurgeSettings.DEFAULT exposes standard operational thresholds")
    void defaultSettingsExposeExpectedThresholds() {
        OutboxPurgeSettings settings = OutboxPurgeSettings.DEFAULT;

        assertThat(settings.retentionDays()).isEqualTo(OutboxPurgeSettings.DEFAULT_RETENTION_DAYS);
        assertThat(settings.batchSize()).isEqualTo(OutboxPurgeSettings.DEFAULT_BATCH_SIZE);
        assertThat(settings.maxBatches()).isEqualTo(OutboxPurgeSettings.DEFAULT_MAX_BATCHES);

        assertThat(settings.retentionDays()).isEqualTo(14);
        assertThat(settings.batchSize()).isEqualTo(500);
        assertThat(settings.maxBatches()).isEqualTo(50);
    }

    @Test
    @DisplayName("OutboxPurgeSettings custom instance correctly retains parameters")
    void customSettingsRetainValues() {
        OutboxPurgeSettings custom = new OutboxPurgeSettings(30, 200, 10);

        assertThat(custom.retentionDays()).isEqualTo(30);
        assertThat(custom.batchSize()).isEqualTo(200);
        assertThat(custom.maxBatches()).isEqualTo(10);
    }
}
