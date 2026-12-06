package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/**
 * Task #3319. A profile that publishes cannot be left without a broker address,
 * or Spring falls back to its localhost:9092 default.
 *
 * <p>This only covers the configuration files. That the publisher can actually
 * start is covered by OutboxPublisherWiringTest, which loads the context.
 */
class KafkaProfileConfigTest {

    /** Profiles with a file of their own, on top of the base configuration. */
    private static final List<String> PROFILES = List.of("dev", "integracion", "prod");

    /** Key holding the broker address. */
    private static final String BOOTSTRAP = "spring.kafka.bootstrap-servers";

    /** Key that turns the publisher on or off. */
    private static final String PUBLISHER_ENABLED = "app.outbox.publisher-enabled";

    // Reads the files under src/main/resources instead of the classpath: in tests the
    // application.properties of src/test/resources shadows the application one, which
    // is exactly the file this test has to verify.
    private Properties load(String fileName) throws IOException {
        Path file = Path.of("src", "main", "resources", fileName);
        assertThat(Files.exists(file)).as("missing %s", file).isTrue();
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    private Properties base() throws IOException {
        return load("application.properties");
    }

    private Properties profile(String name) throws IOException {
        return load("application-" + name + ".properties");
    }

    @Test
    void theBaseConfigurationDefinesTheBroker() throws IOException {
        assertThat(base().getProperty(BOOTSTRAP))
                .as("the broker belongs in the base configuration, not in a single profile")
                .isNotBlank()
                .doesNotContain("localhost");
    }

    @Test
    void theBaseConfigurationDefinesTheSerializers() throws IOException {
        Properties base = base();
        assertThat(base.getProperty("spring.kafka.producer.key-serializer")).isNotBlank();
        assertThat(base.getProperty("spring.kafka.producer.value-serializer")).isNotBlank();
    }

    @Test
    void noProfilePublishesWithoutKnowingWhereTheBrokerIs() throws IOException {
        String baseBroker = base().getProperty(BOOTSTRAP);
        String basePublisher = base().getProperty(PUBLISHER_ENABLED);

        for (String name : PROFILES) {
            Properties profile = profile(name);
            String publisher = profile.getProperty(PUBLISHER_ENABLED, basePublisher);
            if (Boolean.parseBoolean(publisher)) {
                String broker = profile.getProperty(BOOTSTRAP, baseBroker);
                assertThat(broker)
                        .as("profile %s publishes but has no broker configured", name)
                        .isNotBlank();
            }
        }
    }

    @Test
    void devDoesNotPublishBecauseTheLocalComposeHasNoBroker() throws IOException {
        assertThat(profile("dev").getProperty(PUBLISHER_ENABLED))
                .as("dev only brings up Postgres and the service, with no bus")
                .isEqualTo("false");
    }

    @Test
    void closureEventsGoToThePlatformTopicOfTheChallengesDomain() throws IOException {
        // challenges.results is not provisioned by the event bus and auto-create is disabled.
        assertThat(base().getProperty("app.kafka.topic.results")).isEqualTo("challenges.events");
    }
}
