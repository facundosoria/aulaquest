package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reads the shipped application.properties, not the test copy, so the default that a deployment
 * gets without an override is the one under test. The test resources replace the main properties
 * at runtime, which is why the integration tests cannot see this default.
 */
@Tag("unit")
@DisplayName("Default of the T02 teacher membership flag in the shipped configuration")
class T02MembershipDefaultTest {

    /** Main properties file, relative to the module root where Maven runs the tests. */
    private static final Path MAIN_PROPERTIES = Path.of("src/main/resources/application.properties");

    /** Property that switches the real T02 membership adapter on. */
    private static final String MEMBERSHIP_KEY = "reporting.access.t02-membership-enabled";

    @Test
    @DisplayName("The membership flag defaults to true when no environment variable is set")
    void membershipFlag_withoutEnvironmentOverride_defaultsToTrue() throws IOException {
        // GIVEN
        Properties properties = loadMainProperties();

        // WHEN
        String value = properties.getProperty(MEMBERSHIP_KEY);

        // THEN
        assertThat(value).isEqualTo("${REPORTING_T02_MEMBERSHIP_ENABLED:true}");
    }

    @Test
    @DisplayName("The membership flag stays overridable through REPORTING_T02_MEMBERSHIP_ENABLED")
    void membershipFlag_withEnvironmentVariable_isReadFromTheVariable() throws IOException {
        // GIVEN
        Properties properties = loadMainProperties();

        // WHEN
        String value = properties.getProperty(MEMBERSHIP_KEY);

        // THEN
        assertThat(value).startsWith("${REPORTING_T02_MEMBERSHIP_ENABLED:");
    }

    private static Properties loadMainProperties() throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(MAIN_PROPERTIES, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        return properties;
    }
}
