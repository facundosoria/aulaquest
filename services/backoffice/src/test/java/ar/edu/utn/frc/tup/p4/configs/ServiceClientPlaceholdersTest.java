package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;

import java.io.IOException;
import java.io.Reader;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests of the service client placeholders of the main application.properties:
 * the platform template and its Vault Agent provide APP_CLIENT_ID and
 * APP_CLIENT_SECRET, and SERVICE_CLIENT_ID and SERVICE_CLIENT_SECRET win when
 * set. The test resources replace that file, so it is read from disk.
 */
@Tag("unit")
class ServiceClientPlaceholdersTest {

    private static final String CLIENT_ID = "app.integration.service-client.client-id";

    private static final String CLIENT_SECRET = "app.integration.service-client.client-secret";

    @Test
    @DisplayName("The secret the platform renders as APP_CLIENT_SECRET reaches the service client")
    void clientSecret_onlyAppClientSecret_isUsed() throws IOException {
        // GIVEN
        Map<String, Object> environment = Map.of("APP_CLIENT_SECRET", "platform-secret");

        // WHEN
        String secret = resolve(CLIENT_SECRET, environment);

        // THEN
        assertEquals("platform-secret", secret);
    }

    @Test
    @DisplayName("SERVICE_CLIENT_SECRET wins over APP_CLIENT_SECRET when both are set")
    void clientSecret_bothNamesSet_serviceClientSecretWins() throws IOException {
        // GIVEN
        Map<String, Object> environment = Map.of(
                "SERVICE_CLIENT_SECRET", "own-secret",
                "APP_CLIENT_SECRET", "platform-secret");

        // WHEN
        String secret = resolve(CLIENT_SECRET, environment);

        // THEN
        assertEquals("own-secret", secret);
    }

    @Test
    @DisplayName("Without either name the secret stays empty, so the clients are not provisioned")
    void clientSecret_noNameSet_isEmpty() throws IOException {
        // GIVEN
        Map<String, Object> environment = Map.of();

        // WHEN
        String secret = resolve(CLIENT_SECRET, environment);

        // THEN
        assertEquals("", secret);
    }

    @Test
    @DisplayName("The client id the platform renders as APP_CLIENT_ID reaches the service client")
    void clientId_onlyAppClientId_isUsed() throws IOException {
        // GIVEN
        Map<String, Object> environment = Map.of("APP_CLIENT_ID", "platform-id");

        // WHEN
        String clientId = resolve(CLIENT_ID, environment);

        // THEN
        assertEquals("platform-id", clientId);
    }

    @Test
    @DisplayName("SERVICE_CLIENT_ID wins over APP_CLIENT_ID when both are set")
    void clientId_bothNamesSet_serviceClientIdWins() throws IOException {
        // GIVEN
        Map<String, Object> environment = Map.of(
                "SERVICE_CLIENT_ID", "own-id",
                "APP_CLIENT_ID", "platform-id");

        // WHEN
        String clientId = resolve(CLIENT_ID, environment);

        // THEN
        assertEquals("own-id", clientId);
    }

    @Test
    @DisplayName("Without either name the client id defaults to backoffice-service")
    void clientId_noNameSet_defaultsToBackofficeService() throws IOException {
        // GIVEN
        Map<String, Object> environment = Map.of();

        // WHEN
        String clientId = resolve(CLIENT_ID, environment);

        // THEN
        assertEquals("backoffice-service", clientId);
    }

    private static String resolve(String key, Map<String, Object> environment) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(mainPropertiesFile(), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        MutablePropertySources sources = new MutablePropertySources();
        sources.addFirst(new PropertiesPropertySource("application", properties));
        sources.addFirst(new MapPropertySource("environment", environment));
        return new PropertySourcesPropertyResolver(sources).getProperty(key);
    }

    // target/test-classes -> module directory -> src/main/resources, so the
    // test does not depend on the working directory of Maven or the IDE.
    private static Path mainPropertiesFile() {
        try {
            Path testClasses = Path.of(ServiceClientPlaceholdersTest.class.getProtectionDomain().getCodeSource()
                    .getLocation().toURI());
            return testClasses.getParent().getParent()
                    .resolve(Path.of("src", "main", "resources", "application.properties"));
        } catch (URISyntaxException e) {
            throw new IllegalStateException("Cannot locate the module of the test classes", e);
        }
    }
}
