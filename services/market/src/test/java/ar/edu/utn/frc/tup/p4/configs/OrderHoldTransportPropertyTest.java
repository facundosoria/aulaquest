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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verification of {@code market.holds.orders.transport} per profile: {@code http} in dev,
 * {@code kafka} in prod and the base file until Accounting releases tpi-accounting#560, and
 * the deploy compose passing the variable that switches prod to {@code http} without a build.
 */
class OrderHoldTransportPropertyTest {

    private static final String KEY = "market.holds.orders.transport";
    private static final String ENV_VAR = "MARKET_HOLDS_ORDERS_TRANSPORT";

    /**
     * Resolves the transport against a simulated environment and a properties file.
     *
     * @param resourceLocation resource path of the properties file
     * @param environment simulated environment variables
     * @return the resolved value
     * @throws IOException if the property file cannot be loaded
     */
    private String resolve(String resourceLocation, Map<String, Object> environment) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new MapPropertySource("environment", environment));
        sources.addLast(new ResourcePropertySource(resourceLocation));
        PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(sources);
        return resolver.resolveRequiredPlaceholders(resolver.getProperty(KEY));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "classpath:application-prod.properties, kafka",
            "classpath:application-dev.properties, http",
            "file:src/main/resources/application.properties, kafka"
    })
    @DisplayName("Defaults: dev uses http, prod and the base file keep kafka")
    void defaultTransportPerProfile(String resourceLocation, String expected) throws IOException {
        assertThat(resolve(resourceLocation, Map.of())).isEqualTo(expected);
    }

    @Test
    @DisplayName("MARKET_HOLDS_ORDERS_TRANSPORT=http switches prod to the synchronous holds")
    void environmentOverrideSwitchesProdToHttp() throws IOException {
        assertThat(resolve("classpath:application-prod.properties", Map.of(ENV_VAR, "http")))
                .isEqualTo("http");
    }

    @Test
    @DisplayName("The deploy compose passes the variable to the container")
    void deployComposePassesTheVariable() throws IOException {
        assertThat(Files.readString(Path.of(".tpi", "platform", "docker-compose.yml")))
                .contains("MARKET_HOLDS_ORDERS_TRANSPORT: ${MARKET_HOLDS_ORDERS_TRANSPORT:-kafka}");
    }

    @Test
    @DisplayName("The deploy compose passes the chest prize flags off by default")
    void deployComposePassesTheChestPrizeFlags() throws IOException {
        assertThat(Files.readString(Path.of(".tpi", "platform", "docker-compose.yml")))
                .contains("MARKET_CHESTS_COIN_PRIZES_ENABLED: ${MARKET_CHESTS_COIN_PRIZES_ENABLED:-false}")
                .contains("MARKET_CHESTS_XP_PRIZES_ENABLED: ${MARKET_CHESTS_XP_PRIZES_ENABLED:-false}");
    }
}
