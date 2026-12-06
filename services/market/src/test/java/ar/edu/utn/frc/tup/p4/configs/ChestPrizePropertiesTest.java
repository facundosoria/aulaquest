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
 * Verification of {@code market.chests.coin-prizes.enabled} and
 * {@code market.chests.xp-prizes.enabled} property resolution across
 * deployment profiles ({@code prod}, {@code dev}) and the base configuration.
 */
class ChestPrizePropertiesTest {

    private static final String COIN_PRIZES_KEY = "market.chests.coin-prizes.enabled";
    private static final String COIN_PRIZES_ENV_VAR = "MARKET_CHESTS_COIN_PRIZES_ENABLED";

    private static final String XP_PRIZES_KEY = "market.chests.xp-prizes.enabled";
    private static final String XP_PRIZES_ENV_VAR = "MARKET_CHESTS_XP_PRIZES_ENABLED";

    // Loaded from src/main/resources, not the classpath: src/test/resources/application.properties
    // shadows the base file on the test classpath. Paths are relative to the module root (Maven's working dir).
    private static final String BASE = "file:src/main/resources/application.properties";
    private static final String PROD = "file:src/main/resources/application-prod.properties";
    private static final String DEV = "file:src/main/resources/application-dev.properties";

    /**
     * Resolves a key against a simulated environment and property resource.
     *
     * @param resourceLocation resource path of the properties file
     * @param key property key to resolve
     * @param environment simulated environment variables
     * @return the resolved property string value
     * @throws IOException if the property file cannot be loaded
     */
    private String resolve(String resourceLocation, String key, Map<String, Object> environment) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new MapPropertySource("environment", environment));
        sources.addLast(new ResourcePropertySource(resourceLocation));

        PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(sources);
        String configuredValue = resolver.getProperty(key);
        return resolver.resolveRequiredPlaceholders(configuredValue);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "file:src/main/resources/application-prod.properties, false",
            "file:src/main/resources/application-dev.properties, true",
            "file:src/main/resources/application.properties, false"
    })
    @DisplayName("Defaults: dev enables coin prizes by default; prod and base default to false")
    void defaultCoinPrizesEnabledPerProfile(String resourceLocation, String expected) throws IOException {
        assertThat(resolve(resourceLocation, COIN_PRIZES_KEY, new HashMap<>())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "file:src/main/resources/application-prod.properties",
            "file:src/main/resources/application-dev.properties"
    })
    @DisplayName("Environment override to false disables coin prizes in prod and dev")
    void environmentOverrideCanDisableCoinPrizesInDeploymentProfiles(String resourceLocation) throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(COIN_PRIZES_ENV_VAR, "false");

        assertThat(resolve(resourceLocation, COIN_PRIZES_KEY, env)).isEqualTo("false");
    }

    @Test
    @DisplayName("Environment override to true enables coin prizes in base configuration")
    void environmentOverrideCanEnableCoinPrizesInBaseProperties() throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(COIN_PRIZES_ENV_VAR, "true");

        assertThat(resolve(BASE, COIN_PRIZES_KEY, env)).isEqualTo("true");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "file:src/main/resources/application-prod.properties, false",
            "file:src/main/resources/application-dev.properties, true",
            "file:src/main/resources/application.properties, false"
    })
    @DisplayName("Defaults: dev enables XP prizes by default; prod and base default to false")
    void defaultXpPrizesEnabledPerProfile(String resourceLocation, String expected) throws IOException {
        assertThat(resolve(resourceLocation, XP_PRIZES_KEY, new HashMap<>())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "file:src/main/resources/application-prod.properties",
            "file:src/main/resources/application-dev.properties"
    })
    @DisplayName("Environment override to false disables XP prizes in prod and dev")
    void environmentOverrideCanDisableXpPrizesInDeploymentProfiles(String resourceLocation) throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(XP_PRIZES_ENV_VAR, "false");

        assertThat(resolve(resourceLocation, XP_PRIZES_KEY, env)).isEqualTo("false");
    }

    @Test
    @DisplayName("Environment override to true enables XP prizes in base configuration")
    void environmentOverrideCanEnableXpPrizesInBaseProperties() throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(XP_PRIZES_ENV_VAR, "true");

        assertThat(resolve(BASE, XP_PRIZES_KEY, env)).isEqualTo("true");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({PROD + ", false", DEV + ", true"})
    @DisplayName("Profile file overrides the base file when layered ahead of it, as Spring does")
    void profileOverridesBaseWhenLayered(String profileLocation, boolean expected) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new ResourcePropertySource(profileLocation));
        sources.addLast(new ResourcePropertySource(BASE));
        PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(sources);

        assertThat(resolver.getProperty(COIN_PRIZES_KEY, Boolean.class)).isEqualTo(expected);
        assertThat(resolver.getProperty(XP_PRIZES_KEY, Boolean.class)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({PROD, DEV})
    @DisplayName("Environment override to true enables both prizes in prod and dev")
    void environmentOverrideCanEnablePrizesInDeploymentProfiles(String profileLocation) throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(COIN_PRIZES_ENV_VAR, "true");
        env.put(XP_PRIZES_ENV_VAR, "true");

        assertThat(resolve(profileLocation, COIN_PRIZES_KEY, env)).isEqualTo("true");
        assertThat(resolve(profileLocation, XP_PRIZES_KEY, env)).isEqualTo("true");
    }
}
