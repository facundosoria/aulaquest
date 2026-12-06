package ar.edu.utn.frc.tup.p4.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OrganizationPropertiesTest {

    @Test
    void organizationIsolationIsAlwaysEnforcedAndNeverShadowed() {
        for (String legacySetting : new String[] {"off", "shadow", "on"}) {
            OrganizationProperties properties = bind(Map.of("app.organization.multi-org-mode", legacySetting));

            assertThat(properties.enforced()).isTrue();
            assertThat(properties.shadow()).isFalse();
        }
    }

    private OrganizationProperties bind(Map<String, String> source) {
        return new Binder(new MapConfigurationPropertySource(source))
                .bind("app.organization", OrganizationProperties.class)
                .orElseGet(OrganizationProperties::new);
    }
}
