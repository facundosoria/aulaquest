package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompositionPropertiesTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
                    ValidationAutoConfiguration.class))
            .withUserConfiguration(CompositionProperties.class);

    @Test
    void theBudgetIsBoundFromConfigurationAndHasNoValueInCode() {
        assertThatThrownBy(new CompositionProperties()::limits).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.composition.max-components");

        CompositionProperties bound = new Binder(new MapConfigurationPropertySource(
                Map.of("app.composition.max-components", "9"))).bind("app.composition", CompositionProperties.class)
                .get();

        assertThat(bound.limits().maxComponents()).isEqualTo(9);
    }

    @Test
    void theHttpServiceAndSelectionLimitsDefaultAndAreBoundFromConfiguration() {
        CompositionProperties defaults = new Binder(new MapConfigurationPropertySource(
                Map.of("app.composition.max-components", "6"))).bind("app.composition", CompositionProperties.class)
                .get();
        CompositionProperties bound = new Binder(new MapConfigurationPropertySource(
                Map.of("app.composition.max-components", "6", "app.composition.max-http-services", "2",
                        "app.composition.max-selected-components", "3"))).bind("app.composition",
                CompositionProperties.class).get();

        assertThat(defaults.limits().maxHttpServices()).isEqualTo(1);
        assertThat(defaults.limits().maxSelectedComponents()).isEqualTo(4);
        assertThat(bound.limits().maxHttpServices()).isEqualTo(2);
        assertThat(bound.limits().maxSelectedComponents()).isEqualTo(3);
    }

    @Test
    void theShippedApplicationYmlAllowsTwoHttpServicesUnlessTheEnvironmentLowersIt() throws IOException {
        assertThat(shippedMaxHttpServices(Map.of())).isEqualTo(2);
        assertThat(shippedMaxHttpServices(Map.of("COMPOSITION_MAX_HTTP_SERVICES", "1"))).isEqualTo(1);
        assertThat(shippedMaxHttpServices(Map.of("COMPOSITION_MAX_HTTP_SERVICES", "3"))).isEqualTo(3);
    }

    private static int shippedMaxHttpServices(Map<String, Object> environmentVariables) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        List<PropertySource<?>> yaml = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"));
        yaml.forEach(environment.getPropertySources()::addLast);
        environment.getPropertySources().addFirst(new MapPropertySource("env", environmentVariables));
        return environment.getRequiredProperty("app.composition.max-http-services", Integer.class);
    }

    @Test
    void aLimitBelowOneStopsTheApplicationAtStartup() {
        context.withPropertyValues("app.composition.max-components=4", "app.composition.max-http-services=0")
                .run(started -> assertThat(started).hasFailed());
        context.withPropertyValues("app.composition.max-components=4", "app.composition.max-selected-components=0")
                .run(started -> assertThat(started).hasFailed());
    }

    @Test
    void aBudgetBelowOneIsRefusedWhenTheLimitsAreRead() {
        CompositionProperties zero = new CompositionProperties();
        zero.setMaxComponents(0);

        assertThatThrownBy(zero::limits).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aMissingOrNonPositiveBudgetStopsTheApplicationAtStartup() {
        context.run(started -> assertThat(started).hasFailed());
        context.withPropertyValues("app.composition.max-components=0").run(started -> assertThat(started).hasFailed());
        context.withPropertyValues("app.composition.max-components=4").run(started -> assertThat(started)
                .hasNotFailed().getBean(CompositionProperties.class).extracting(CompositionProperties::getMaxComponents)
                .isEqualTo(4));
    }
}
