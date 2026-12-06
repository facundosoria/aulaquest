package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the variable names the platform injects. This class of bug already
 * shipped twice: the micro read SPRING_DATASOURCE_URL while the platform
 * injected DB_URL, and later read APP_KAFKA_BOOTSTRAP_SERVERS while the
 * platform injected KAFKA_SERVERS. Both times the micro started clean and
 * silently talked to nothing.
 */
class PlatformVariableMappingTest {

    /**
     * Reads the real file, not the classpath: src/test/resources shadows
     * application.properties during tests, so the classpath copy is the test
     * one and would never catch a wrong mapping in production config.
     * @param name file under src/main/resources
     * @return the parsed properties
     * @throws IOException when the file cannot be read
     */
    private Properties mainResource(String name) throws IOException {
        Properties properties = new Properties();
        Path path = Path.of("src", "main", "resources", name);
        assertTrue(Files.exists(path), name + " must exist under src/main/resources");
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }

    @Test
    void readsTheBrokerAddressThePlatformInjects() throws IOException {
        String value = mainResource("application-prod.properties")
                .getProperty("app.kafka.bootstrap-servers");

        assertNotNull(value);
        assertTrue(value.contains("${KAFKA_SERVERS:"),
                "the platform injects KAFKA_SERVERS; production must not fall back to localhost");
        assertTrue(!value.contains("localhost"));
    }

    @Test
    void readsTheDatabaseUrlThePlatformInjects() throws IOException {
        Properties properties = mainResource("application-prod.properties");

        assertTrue(properties.getProperty("spring.datasource.url").contains("${DB_URL:"),
                "the platform injects DB_URL, not SPRING_DATASOURCE_URL");
    }

    @Test
    void registersInEurekaUnlessSomebodyOptsOut() throws IOException {
        String value = mainResource("application.properties")
                .getProperty("eureka.client.enabled");

        assertEquals("${EUREKA_CLIENT_ENABLED:true}", value,
                "a false default leaves the micro unregistered and the gateway "
                        + "answers 503 on the whole segment, with no error anywhere");
    }
}
