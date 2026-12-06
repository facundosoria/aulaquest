package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCache;
import ar.edu.utn.frc.tup.p4.shared.integration.administration.ParameterCatalog;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AttemptExpirationPropertiesTest {

    @Test
    @DisplayName("should initialize durations with configured hours and defaults")
    void shouldInitializeDurationsWithConfiguredHours() {
        AttemptExpirationProperties properties = new AttemptExpirationProperties(24, 72);

        assertThat(properties.getPracticalDeadline()).isEqualTo(Duration.ofHours(24));
        assertThat(properties.getTheoreticalDeadline()).isEqualTo(Duration.ofHours(72));
        assertThat(properties.getManualDeadline()).isEqualTo(Duration.ofHours(168));
        assertThat(properties.getAbandonedDeadline()).isEqualTo(Duration.ofHours(48));
        assertThat(properties.getSyncProvisioningTimeout())
                .isEqualTo(Duration.ofHours(AttemptExpirationProperties.DEFAULT_SYNC_PROVISIONING_TIMEOUT_HOURS));
    }

    @Test
    @DisplayName("should initialize all durations with explicit hours")
    void shouldInitializeAllDurationsWithExplicitHours() {
        AttemptExpirationProperties properties = new AttemptExpirationProperties(12, 36, 72, 24);

        assertThat(properties.getPracticalDeadline()).isEqualTo(Duration.ofHours(12));
        assertThat(properties.getTheoreticalDeadline()).isEqualTo(Duration.ofHours(36));
        assertThat(properties.getManualDeadline()).isEqualTo(Duration.ofHours(72));
        assertThat(properties.getAbandonedDeadline()).isEqualTo(Duration.ofHours(24));
    }

    @Test
    @DisplayName("should keep the configured sync provisioning age and floor it at one hour")
    void shouldKeepTheConfiguredSyncProvisioningAge() {
        AttemptExpirationProperties configured =
                new AttemptExpirationProperties(24, 72, 168, 48, false, 3);
        AttemptExpirationProperties floored =
                new AttemptExpirationProperties(24, 72, 168, 48, false, 0);

        assertThat(configured.getSyncProvisioningTimeout()).isEqualTo(Duration.ofHours(3));
        assertThat(floored.getSyncProvisioningTimeout()).isEqualTo(Duration.ofHours(1));
    }

    @Test
    @DisplayName("should resolve dynamic deadlines from ParameterCache and fallback when absent")
    void shouldResolveDynamicDeadlinesFromParameterCache() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ParameterCache cache = new ParameterCache();
        AttemptExpirationProperties properties = new AttemptExpirationProperties(24, 72, 168, 48);
        properties.setParameterCache(cache);

        assertThat(properties.getPracticalDeadline()).isEqualTo(Duration.ofHours(24));
        assertThat(properties.getTheoreticalDeadline()).isEqualTo(Duration.ofHours(72));
        assertThat(properties.getManualDeadline()).isEqualTo(Duration.ofHours(168));
        assertThat(properties.getAbandonedDeadline()).isEqualTo(Duration.ofHours(48));

        cache.update(ParameterCatalog.PRACTICAL_DEADLINE_HOURS_KEY, mapper.readTree("36"), 1);
        cache.update(ParameterCatalog.THEORETICAL_DEADLINE_HOURS_KEY, mapper.readTree("96"), 1);
        cache.update(ParameterCatalog.MANUAL_DEADLINE_HOURS_KEY, mapper.readTree("240"), 1);
        cache.update(ParameterCatalog.ABANDONED_DEADLINE_HOURS_KEY, mapper.readTree("60"), 1);

        assertThat(properties.getPracticalDeadline()).isEqualTo(Duration.ofHours(36));
        assertThat(properties.getTheoreticalDeadline()).isEqualTo(Duration.ofHours(96));
        assertThat(properties.getManualDeadline()).isEqualTo(Duration.ofHours(240));
        assertThat(properties.getAbandonedDeadline()).isEqualTo(Duration.ofHours(60));
    }

    @Test
    @DisplayName("should resolve dynamic deadlines from the attempt organization")
    void shouldResolveOrganizationSpecificDeadlines() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        ParameterCache cache = new ParameterCache();
        UUID organizationId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
        UUID otherOrganizationId = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
        AttemptExpirationProperties properties = new AttemptExpirationProperties(24, 72, 168, 48);
        properties.setParameterCache(cache);
        cache.update(null, ParameterCatalog.THEORETICAL_DEADLINE_HOURS_KEY, mapper.readTree("96"), 1);
        cache.update(organizationId, ParameterCatalog.THEORETICAL_DEADLINE_HOURS_KEY, mapper.readTree("120"), 2);

        assertThat(properties.getTheoreticalDeadline(organizationId)).isEqualTo(Duration.ofHours(120));
        assertThat(properties.getTheoreticalDeadline(otherOrganizationId)).isEqualTo(Duration.ofHours(96));
        assertThat(properties.getTheoreticalDeadline()).isEqualTo(Duration.ofHours(96));
    }
}
