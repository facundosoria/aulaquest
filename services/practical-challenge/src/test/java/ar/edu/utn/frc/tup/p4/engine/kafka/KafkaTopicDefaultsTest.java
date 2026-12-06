package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.events.kafka.PlatformEventBusProperties;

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

/**
 * The topics have one source of truth: the defaults of the properties classes
 * and the ones of {@code application.yml} are the same real names.
 */
class KafkaTopicDefaultsTest {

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
    void theSandboxTopicsOfTheClassMatchTheYml() {
        EngineKafkaProperties defaults = new EngineKafkaProperties();

        assertEquals("sandbox.events", defaults.getResultTopic());
        assertEquals("sandbox.events.DLT", defaults.getDeadLetterTopic());
        assertEquals(environment.getProperty("app.engine.kafka.result-topic"), defaults.getResultTopic());
        assertEquals(environment.getProperty("app.engine.kafka.dead-letter-topic"), defaults.getDeadLetterTopic());
    }

    @Test
    void theMotorTopicOfTheClassMatchesTheYml() {
        PlatformEventBusProperties defaults = new PlatformEventBusProperties();

        assertEquals("challenges.events", defaults.getTopic());
        assertEquals(environment.getProperty("app.events.kafka.topic"), defaults.getTopic());
    }

    @Test
    void theRestOfTheDefaultsOfTheClassesAlsoMatchTheYml() {
        EngineKafkaProperties engine = new EngineKafkaProperties();
        PlatformEventBusProperties bus = new PlatformEventBusProperties();

        assertEquals(environment.getProperty("app.engine.kafka.result-event-type"), engine.getResultEventType());
        assertEquals(environment.getProperty("app.engine.kafka.group-id"), engine.getGroupId());
        assertEquals(environment.getProperty("app.events.kafka.challenge-corrected-event-type"),
                bus.getChallengeCorrectedEventType());
        assertEquals(environment.getProperty("app.events.kafka.producer"), bus.getProducer());
        assertEquals(environment.getProperty("app.events.kafka.enabled", Boolean.class), bus.isEnabled());
    }
}
