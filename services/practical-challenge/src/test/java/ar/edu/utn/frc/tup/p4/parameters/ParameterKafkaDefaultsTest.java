package ar.edu.utn.frc.tup.p4.parameters;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * The administration topic and its dead-letter topic are provisioned by the event bus owner
 * ({@code event-bus/init-topics.sh}, with topic auto-creation disabled), so the defaults must be the names the
 * shared contract fixes, and the defaults of the class and of {@code application.yml} must be the same.
 */
class ParameterKafkaDefaultsTest {

    private StandardEnvironment environment;

    @BeforeEach
    void loadsTheYmlWithoutAnyOverride() throws IOException {
        environment = new StandardEnvironment();
        // Nothing from the machine can override a default the test compares.
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new MapPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, Map.of()));
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
                new MapPropertySource(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, Map.of()));
        for (PropertySource<?> source : new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))) {
            environment.getPropertySources().addLast(source);
        }
    }

    @Test
    void theTopicsAreTheOnesTheEventBusProvisions() {
        ParameterKafkaProperties defaults = new ParameterKafkaProperties();

        assertEquals("administration.events", defaults.getTopic());
        assertEquals("administration.events.DLT", defaults.getDeadLetterTopic());
    }

    @Test
    void theDefaultsOfTheClassMatchTheYml() {
        ParameterKafkaProperties defaults = new ParameterKafkaProperties();

        assertEquals(environment.getProperty("app.parameters.kafka.topic"), defaults.getTopic());
        assertEquals(environment.getProperty("app.parameters.kafka.dead-letter-topic"),
                defaults.getDeadLetterTopic());
        assertEquals(environment.getProperty("app.parameters.kafka.group-id"), defaults.getGroupId());
        assertEquals(environment.getProperty("app.parameters.kafka.enabled", Boolean.class), defaults.isEnabled());
    }

    @Test
    void theConsumerStaysOffByDefault() {
        assertFalse(new ParameterKafkaProperties().isEnabled());
    }
}
