package ar.edu.utn.frc.tup.p4.composition.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.WebStackSettings;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WebStackPropertiesTest {

    private static WebStackProperties bind(Map<String, String> values) {
        return new Binder(new MapConfigurationPropertySource(values)).bind("app.fullstack", WebStackProperties.class)
                .orElseGet(WebStackProperties::new);
    }

    @Test
    void everythingIsOffAndEmptyByDefault() {
        WebStackProperties defaults = new WebStackProperties();

        assertThat(defaults.settingsOf("spring-boot")).isEqualTo(WebStackSettings.NONE);
        assertThat(defaults.getStacks()).isEmpty();
        assertThat(defaults.contract(new DefaultResourceLoader()).stacks()).hasSize(10);
    }

    @Test
    void aStackIsBoundFromItsOwnSection() {
        WebStackProperties bound = bind(Map.of("app.fullstack.stacks.spring-boot.enabled", "true",
                "app.fullstack.stacks.spring-boot.grading-profile-id", "java21-spring",
                "app.fullstack.stacks.spring-boot.template-repository", "org/t",
                "app.fullstack.stacks.spring-boot.template-commit-sha", "a".repeat(40)));

        assertThat(bound.settingsOf("spring-boot")).isEqualTo(
                new WebStackSettings(true, "java21-spring", "org/t", "a".repeat(40)));
        assertThat(bound.settingsOf("aspnet-core")).isEqualTo(WebStackSettings.NONE);
    }

    @Test
    void theContractIsReadFromTheConfiguredLocationAndValidated() {
        WebStackProperties configured = bind(Map.of("app.fullstack.contract-location",
                "classpath:fullstack/web-stacks-v1.json"));

        WebStackContract contract = configured.contract(new DefaultResourceLoader());

        assertThat(contract.stacks()).hasSize(10);
    }

    @Test
    void onlyClasspathAndFileLocationsAreAcceptedForTheContract() {
        for (String location : new String[] {"http://evil.example/web-stacks.json", "https://x/y.json",
                "ftp://x/y.json", "jar:file:/x.jar!/y.json", "relative.json"}) {
            WebStackProperties remote = bind(Map.of("app.fullstack.contract-location", location));

            assertThatThrownBy(() -> remote.contract(new DefaultResourceLoader()))
                    .as(location).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("classpath: or file:");
        }
    }

    @Test
    void aMissingContractFileStopsStartupInsteadOfHidingTheProblem() {
        WebStackProperties missing = bind(Map.of("app.fullstack.contract-location", "classpath:nope.json"));

        assertThatThrownBy(() -> missing.contract(new DefaultResourceLoader()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("app.fullstack.contract-location");
    }
}
