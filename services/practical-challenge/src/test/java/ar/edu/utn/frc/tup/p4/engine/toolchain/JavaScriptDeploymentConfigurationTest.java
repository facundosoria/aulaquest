package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.demo.DemoEnvironmentPostProcessor;
import ar.edu.utn.frc.tup.p4.dtos.PracticalTechnologyResponse;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/** Loads the shipped configuration, rather than duplicating its defaults in mocks. */
class JavaScriptDeploymentConfigurationTest {

    private static final String ENABLED_VARIABLE = "APP_TOOLCHAIN_JAVASCRIPT_ENABLED";
    private static final String ENABLED_PROPERTY = "app.toolchain.javascript.enabled";
    private static final String TEMPLATE = "Plataforma-Unificada-TPI/base-template-javascript";
    private static final String TEMPLATE_SHA = "45641f57b0cc09e89aa35337f0ec112b6de61c37";

    @Test
    void shippedDefaultsKeepJavaScriptOffAndPreserveItsPinnedTemplate() throws IOException {
        MockEnvironment environment = configuredEnvironment(Map.of());

        assertThat(catalog(environment)).containsExactly("JAVA", "SQL", "TYPESCRIPT", "CSHARP");
        assertThat(template(environment)).isEqualTo(new ResolvedBaseTemplate(TEMPLATE, TEMPLATE_SHA));
    }

    @Test
    void explicitEnvironmentOptInAdvertisesJavaScriptAndResolvesTheShippedPin() throws IOException {
        MockEnvironment environment = configuredEnvironment(Map.of(ENABLED_VARIABLE, "true"));

        assertThat(catalog(environment)).containsExactly("JAVA", "JAVASCRIPT", "SQL", "TYPESCRIPT", "CSHARP");
        assertThat(template(environment)).isEqualTo(new ResolvedBaseTemplate(TEMPLATE, TEMPLATE_SHA));
    }

    @Test
    void environmentCanDisableJavaScriptEvenWhenALowerPriorityProfileEnablesIt() throws IOException {
        MockEnvironment environment = configuredEnvironment(Map.of(ENABLED_VARIABLE, "false"));
        environment.getPropertySources().addAfter("deploymentEnvironment",
                new MapPropertySource("enabledProfile", Map.of(ENABLED_PROPERTY, "true")));

        assertThat(environment.getProperty(ENABLED_PROPERTY, Boolean.class)).isFalse();
        assertThat(catalog(environment)).containsExactly("JAVA", "SQL", "TYPESCRIPT", "CSHARP");
    }

    @Test
    void deploymentCanOverrideBothTemplateRepositoryAndCommit() throws IOException {
        String repository = "configured-org/node-template";
        String sha = "a".repeat(40);
        MockEnvironment environment = configuredEnvironment(Map.of(ENABLED_VARIABLE, "true",
                "APP_TOOLCHAIN_JAVASCRIPT_BASE_TEMPLATE_REPOSITORY", repository,
                "APP_TOOLCHAIN_JAVASCRIPT_BASE_TEMPLATE_COMMIT_SHA", sha));

        assertThat(template(environment)).isEqualTo(new ResolvedBaseTemplate(repository, sha));
    }

    @Test
    void demoDoesNotAdvertiseJavaScriptJustBecauseItsLocalTemplateExists() throws IOException {
        MockEnvironment environment = configuredEnvironment(Map.of());
        environment.withProperty("app.demo.enabled", "true");
        environment.setActiveProfiles("dev");

        new DemoEnvironmentPostProcessor().postProcessEnvironment(environment, new SpringApplication());

        assertThat(environment.getProperty("app.toolchain.javascript.base-template-repository"))
                .isEqualTo("demo://git/base-template-javascript");
        assertThat(catalog(environment)).containsExactly("JAVA", "SQL", "TYPESCRIPT", "CSHARP");
    }

    private static MockEnvironment configuredEnvironment(Map<String, Object> variables) throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addLast(new ResourcePropertySource("shippedApplicationProperties",
                new FileSystemResource("src/main/resources/application.properties")));
        environment.getPropertySources().addFirst(
                new SystemEnvironmentPropertySource("deploymentEnvironment", variables));
        return environment;
    }

    private static List<String> catalog(MockEnvironment environment) {
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule(),
                new JavaScriptToolchainModule(), new TypeScriptToolchainModule()),
                ToolchainProperties.from(environment));
        return new PracticalTechnologyCatalogService(registry, SqlFeature.disabled(),
                ToolchainProperties.from(environment)).catalog().technologies()
                .stream().filter(PracticalTechnologyResponse::available).map(PracticalTechnologyResponse::language)
                .filter(Objects::nonNull).toList();
    }

    private static ResolvedBaseTemplate template(MockEnvironment environment) {
        return new BaseTemplateResolver(environment).resolve(null, null, null, null,
                ProgrammingLanguage.JAVASCRIPT);
    }
}
