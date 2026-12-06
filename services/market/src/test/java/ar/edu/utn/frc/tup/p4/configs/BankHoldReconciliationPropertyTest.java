package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertySourcesPropertyResolver;
import org.springframework.core.io.support.ResourcePropertySource;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verification of {@code bank-hold.reconciliation.enabled} property resolution
 * across deployment profiles ({@code prod}, {@code dev}) and the base configuration.
 */
class BankHoldReconciliationPropertyTest {

    private static final String KEY = "bank-hold.reconciliation.enabled";
    private static final String ENV_VAR = "BANK_HOLD_RECONCILIATION_ENABLED";

    /**
     * Resolves {@code bank-hold.reconciliation.enabled} against a simulated environment
     * and property resource, including the property's environment-variable placeholder.
     *
     * @param resourceLocation resource path of the properties file
     * @param environment simulated environment variables
     * @return the resolved property string value
     * @throws IOException if the property file cannot be loaded
     */
    private String resolve(String resourceLocation, Map<String, Object> environment) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new MapPropertySource("environment", environment));
        sources.addLast(new ResourcePropertySource(resourceLocation));

        PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(sources);
        String configuredValue = resolver.getProperty(KEY);
        return resolver.resolveRequiredPlaceholders(configuredValue);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "classpath:application-prod.properties, true",
            "classpath:application-dev.properties, true",
            "file:src/main/resources/application.properties, false"
    })
    @DisplayName("Defaults: prod and dev enable reconciliation by default; base defaults to false for test determinism")
    void defaultReconciliationEnabledPerProfile(String resourceLocation, String expected) throws IOException {
        assertThat(resolve(resourceLocation, new HashMap<>())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "classpath:application-prod.properties",
            "classpath:application-dev.properties"
    })
    @DisplayName("Environment override to false disables reconciliation in prod and dev")
    void environmentOverrideCanDisableInDeploymentProfiles(String resourceLocation) throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(ENV_VAR, "false");

        assertThat(resolve(resourceLocation, env)).isEqualTo("false");
    }

    @Test
    @DisplayName("Environment override to true enables reconciliation in base configuration")
    void environmentOverrideCanEnableInBaseProperties() throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(ENV_VAR, "true");

        assertThat(resolve("file:src/main/resources/application.properties", env)).isEqualTo("true");
    }
}
