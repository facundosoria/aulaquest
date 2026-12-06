package com.utn.socialnotifications.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/**
 * Validates that Flyway migrations and JPA schema validation are decoupled from the {@code kafka}
 * profile and enabled by default in the base configuration, while remaining disabled in {@code dev} (H2).
 */
class FlywayProfileDecouplingTest {

    private static final List<String> BASE_SEARCH_PATHS = List.of(
            "src/main/resources",
            "notificaciones/src/main/resources");

    @Test
    void baseConfigurationEnablesFlywayAndJpaValidationByDefault() throws IOException {
        final Properties baseProps = loadProperties("application.properties");

        assertThat(baseProps.getProperty("spring.flyway.enabled"))
                .as("Flyway must be enabled by default in base application.properties")
                .isEqualTo("true");
        assertThat(baseProps.getProperty("spring.flyway.locations"))
                .as("Flyway locations must point to db/migration in base application.properties")
                .isEqualTo("classpath:db/migration");
        assertThat(baseProps.getProperty("spring.jpa.hibernate.ddl-auto"))
                .as("Hibernate schema ddl-auto must validate by default in base application.properties")
                .isEqualTo("validate");
        assertThat(baseProps.getProperty("spring.jpa.open-in-view"))
                .isEqualTo("false");
        assertThat(baseProps.getProperty("spring.jpa.properties.hibernate.jdbc.time_zone"))
                .isEqualTo("UTC");
    }

    @Test
    void kafkaProfileDoesNotDefineFlywayOrJpaSchemaValidation() throws IOException {
        final Properties kafkaProps = loadProperties("application-kafka.properties");

        assertThat(kafkaProps.getProperty("spring.flyway.enabled"))
                .as("kafka profile must not define spring.flyway.enabled")
                .isNull();
        assertThat(kafkaProps.getProperty("spring.flyway.locations"))
                .as("kafka profile must not define spring.flyway.locations")
                .isNull();
        assertThat(kafkaProps.getProperty("spring.jpa.hibernate.ddl-auto"))
                .as("kafka profile must not define spring.jpa.hibernate.ddl-auto")
                .isNull();
        assertThat(kafkaProps.getProperty("spring.jpa.open-in-view"))
                .as("kafka profile must not define spring.jpa.open-in-view")
                .isNull();
        assertThat(kafkaProps.getProperty("spring.jpa.properties.hibernate.jdbc.time_zone"))
                .as("kafka profile must not define hibernate.jdbc.time_zone")
                .isNull();
    }

    @Test
    void devProfileExplicitlyDisablesFlywayForH2() throws IOException {
        final Properties devProps = loadProperties("application-dev.properties");

        assertThat(devProps.getProperty("spring.flyway.enabled"))
                .as("dev profile must explicitly disable Flyway because H2 does not support PostgreSQL plpgsql syntax")
                .isEqualTo("false");
        assertThat(devProps.getProperty("spring.jpa.hibernate.ddl-auto"))
                .as("dev profile uses create-drop for in-memory H2 schema")
                .isEqualTo("create-drop");
    }

    private Properties loadProperties(final String fileName) throws IOException {
        for (String searchPath : BASE_SEARCH_PATHS) {
            final Path candidate = Path.of(searchPath, fileName);
            if (Files.exists(candidate)) {
                final Properties properties = new Properties();
                try (InputStream stream = Files.newInputStream(candidate)) {
                    properties.load(stream);
                }
                return properties;
            }
        }
        throw new IllegalStateException("Could not find configuration file " + fileName + " in candidate paths");
    }
}
