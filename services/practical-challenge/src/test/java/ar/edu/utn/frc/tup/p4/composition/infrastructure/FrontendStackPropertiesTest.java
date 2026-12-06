package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** The shipped properties opt the JavaScript and TypeScript frontend stacks in, so they are available by default. */
class FrontendStackPropertiesTest {

    @Test
    void shippedPropertiesEnableBothFrontendStacksWithTheVitestProfile() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addLast(new ResourcePropertySource("shipped",
                new FileSystemResource("src/main/resources/application.properties")));
        WebStackProperties bound = new Binder(ConfigurationPropertySources.get(environment),
                new PropertySourcesPlaceholdersResolver(environment))
                .bind("app.fullstack", WebStackProperties.class).get();

        for (String stackId : new String[] {"javascript-frontend", "typescript-frontend"}) {
            WebStackSettings settings = bound.settingsOf(stackId);
            assertThat(settings.enabled()).as("%s enabled", stackId).isTrue();
            assertThat(settings.gradingProfileId()).as("%s profile", stackId).isEqualTo("node22-vitest");
        }
    }
}
