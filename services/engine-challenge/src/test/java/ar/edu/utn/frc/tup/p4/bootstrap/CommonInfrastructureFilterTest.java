package ar.edu.utn.frc.tup.p4.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.challenges.controller.ChallengeController;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.ProductionRuntimeConfigurationValidator;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.type.classreading.SimpleMetadataReaderFactory;

/** Protects the explicit infrastructure allowlist from accidental component scanning. */
class CommonInfrastructureFilterTest {

    private final CommonInfrastructureFilter filter = new CommonInfrastructureFilter();
    private final SimpleMetadataReaderFactory metadata =
            new SimpleMetadataReaderFactory(new DefaultResourceLoader());

    @Test
    void matchesAnExplicitlyOwnedInfrastructureComponent() throws IOException {
        assertThat(matches(GatewayIdentityFilter.class)).isTrue();
    }

    @Test
    void matchesTheProductionRuntimeConfigurationValidator() throws IOException {
        assertThat(matches(ProductionRuntimeConfigurationValidator.class)).isTrue();
    }

    @Test
    void rejectsBusinessComponentsOutsideTheInfrastructureAllowlist() throws IOException {
        assertThat(matches(ChallengeController.class)).isFalse();
    }

    private boolean matches(Class<?> type) throws IOException {
        return filter.match(metadata.getMetadataReader(type.getName()), metadata);
    }
}
