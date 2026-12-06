package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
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
 * Resolution of {@code spring.kafka.bootstrap-servers} in the {@code prod} and {@code dev} profiles when the
 * platform only passes {@code KAFKA_SERVERS} (US-5225 / Task-5228).
 */
class KafkaBootstrapServersPropertyTest {

    private static final String KEY = "spring.kafka.bootstrap-servers";
    private static final String PLATFORM_VAR = "KAFKA_SERVERS";
    private static final String EXPLICIT_VAR = "SPRING_KAFKA_BOOTSTRAP_SERVERS";

    /**
     * Resolves the bootstrap servers of a profile file against a simulated environment.
     *
     * @param profileFile classpath properties file of the profile
     * @param environment simulated environment variables
     * @return the resolved value of {@code spring.kafka.bootstrap-servers}
     * @throws IOException if the profile file cannot be loaded
     */
    private String resolve(String profileFile, Map<String, Object> environment) throws IOException {
        MutablePropertySources sources = new MutablePropertySources();
        sources.addLast(new MapPropertySource("environment", environment));
        sources.addLast(new ResourcePropertySource("classpath:" + profileFile));
        return new PropertySourcesPropertyResolver(sources).getProperty(KEY);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "application-prod.properties",
            "application-dev.properties"
    })
    @DisplayName("Only KAFKA_SERVERS defined: the platform variable is used")
    void usesPlatformVariableWhenOnlyItIsDefined(String profileFile) throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(PLATFORM_VAR, "platform-bus:29092");

        assertThat(resolve(profileFile, env)).isEqualTo("platform-bus:29092");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "application-prod.properties",
            "application-dev.properties"
    })
    @DisplayName("Both variables defined: the explicit SPRING_KAFKA_BOOTSTRAP_SERVERS wins")
    void explicitSpringVariableWinsOverPlatformVariable(String profileFile) throws IOException {
        Map<String, Object> env = new HashMap<>();
        env.put(EXPLICIT_VAR, "kafka:9092");
        env.put(PLATFORM_VAR, "platform-bus:29092");

        assertThat(resolve(profileFile, env)).isEqualTo("kafka:9092");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "application-prod.properties, ''",
            "application-dev.properties, event-bus:29092"
    })
    @DisplayName("No variable defined: dev keeps event-bus:29092, prod resolves blank (no localhost fallback)")
    void keepsProfileDefaultWhenNoVariableIsDefined(String profileFile, String expectedDefault) throws IOException {
        assertThat(resolve(profileFile, new HashMap<>())).isEqualTo(expectedDefault);
    }
}
