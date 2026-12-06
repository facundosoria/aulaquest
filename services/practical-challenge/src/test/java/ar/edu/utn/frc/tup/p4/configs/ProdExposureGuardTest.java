package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the diagnostic surfaces the production profile must not expose (issue #349): the H2 console and the
 * Swagger UI stay off in prod, while the OpenAPI spec stays served under the public prefix and never documents
 * the actuator.
 */
class ProdExposureGuardTest {

    @Test
    void theProdProfileDoesNotEnableTheH2Console() throws IOException {
        MockEnvironment environment = environmentFor("application-prod.properties", "prod");

        assertThat(environment.getProperty("spring.h2.console.enabled", Boolean.class, false))
                .as("spring.h2.console.enabled under prod")
                .isFalse();
    }

    @Test
    void theProdProfileDisablesTheSwaggerUi() throws IOException {
        MockEnvironment environment = environmentFor("application-prod.properties", "prod");

        assertThat(environment.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
    }

    @Test
    void theDevProfileEnablesTheH2ConsoleSoTheProdAssertionCanFail() throws IOException {
        MockEnvironment environment = environmentFor("application-dev.properties", "dev");

        assertThat(environment.getProperty("spring.h2.console.enabled", Boolean.class, false))
                .as("spring.h2.console.enabled under dev")
                .isTrue();
    }

    @Test
    void theBasePropertiesKeepTheSpecEnabledButNeverDocumentTheActuator() throws IOException {
        // The test classpath shadows application.properties with the test copy, so read the main file directly.
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addLast(
                new ResourcePropertySource(new FileSystemResource("src/main/resources/application.properties")));

        assertThat(environment.getProperty("springdoc.show-actuator")).isEqualTo("false");
        assertThat(environment.getProperty("springdoc.api-docs.enabled", Boolean.class, true)).isTrue();
    }

    private static MockEnvironment environmentFor(String resource, String profile) throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        environment.getPropertySources().addLast(new ResourcePropertySource(new ClassPathResource(resource)));
        return environment;
    }
}
