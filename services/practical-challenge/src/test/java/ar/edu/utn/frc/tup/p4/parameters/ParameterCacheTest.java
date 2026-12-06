package ar.edu.utn.frc.tup.p4.parameters;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParameterCacheTest {

    private static final String KEY = "t05.inline.max_written_answer";
    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final ObjectMapper mapper = new ObjectMapper();
    private final ParameterCache cache = new ParameterCache();

    @Test
    void tenantValuesAreIsolatedAndNeverFallBackToThePlatformDefault() throws Exception {
        cache.updatePlatformDefault(KEY, mapper.readTree("700"), 1);
        cache.update(ORGANIZATION_A, KEY, mapper.readTree("900"), 1);

        assertThat(cache.getOrganizationInteger(ORGANIZATION_A, KEY, 50, 5000)).isEqualTo(900);
        assertThat(cache.getPlatformInteger(KEY, 50, 5000)).isEqualTo(700);
        assertThatThrownBy(() -> cache.getOrganizationInteger(ORGANIZATION_B, KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503 SERVICE_UNAVAILABLE");
    }

    @Test
    void organizationAndPlatformVersionsAreIndependent() throws Exception {
        cache.updatePlatformDefault(KEY, mapper.readTree("700"), 8);

        assertThat(cache.update(ORGANIZATION_A, KEY, mapper.readTree("900"), 1)).isTrue();
        assertThat(cache.getOrganizationInteger(ORGANIZATION_A, KEY, 50, 5000)).isEqualTo(900);
        assertThatThrownBy(() -> cache.getOrganizationInteger(ORGANIZATION_B, KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(cache.update(ORGANIZATION_A, KEY, mapper.readTree("100"), 1)).isFalse();
        assertThat(cache.update(ORGANIZATION_A, KEY, mapper.readTree("950"), 2)).isTrue();
    }

    @Test
    void unusableOrganizationValueFailsClosed() throws Exception {
        cache.update(ORGANIZATION_A, KEY, mapper.readTree("\"many\""), 1);

        assertThatThrownBy(() -> cache.getOrganizationInteger(ORGANIZATION_A, KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503 SERVICE_UNAVAILABLE");
    }

    @Test
    void tenantReadRequiresAnOrganization() {
        assertThatThrownBy(() -> cache.getOrganizationInteger(null, KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503 SERVICE_UNAVAILABLE");
    }

    @Test
    void platformInvalidationDoesNotClearTenantOverrides() throws Exception {
        cache.updatePlatformDefault(KEY, mapper.readTree("700"), 1);
        cache.update(ORGANIZATION_A, KEY, mapper.readTree("900"), 1);

        cache.invalidatePlatformDefault(KEY);

        assertThat(cache.getOrganizationInteger(ORGANIZATION_A, KEY, 50, 5000)).isEqualTo(900);
        assertThatThrownBy(() -> cache.getPlatformInteger(KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class);
    }
}
