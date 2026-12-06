package ar.edu.utn.frc.tup.p4.migration;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.PropertySourcesPropertyResolver;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks the development seed organization comes only from an explicit environment value. */
class DevOrganizationPlaceholderConfigurationTest {

    private static final String ORGANIZATION_ID = "11111111-2222-4333-8444-555555555555";

    @Test
    void bindsTheRequiredOrganizationEnvironmentVariableToTheFlywayPlaceholder() throws IOException {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(Path.of("src/main/resources/application-dev.properties"))) {
            properties.load(input);
        }

        MutablePropertySources sources = new MutablePropertySources();
        sources.addFirst(new MapPropertySource("environment", Map.of("DEV_ORGANIZATION_ID", ORGANIZATION_ID)));
        sources.addLast(new PropertiesPropertySource("application-dev", properties));
        PropertySourcesPropertyResolver resolver = new PropertySourcesPropertyResolver(sources);

        assertEquals("${DEV_ORGANIZATION_ID}",
                properties.getProperty("spring.flyway.placeholders.dev_organization_id"));
        assertEquals(ORGANIZATION_ID,
                resolver.getProperty("spring.flyway.placeholders.dev_organization_id"));
    }

    @Test
    void composeRequiresTheSameEnvironmentValueForTheAppAndFlywayCli() throws IOException {
        String compose = Files.readString(Path.of(".compose/docker-compose-dev.yml"));

        assertTrue(compose.contains("DEV_ORGANIZATION_ID: ${DEV_ORGANIZATION_ID:?required}"));
        assertTrue(compose.contains("-placeholders.dev_organization_id=${DEV_ORGANIZATION_ID:?required}"));
        assertFalse(compose.contains("00000000-0000-4000-8000-000000000001"));
    }
}
