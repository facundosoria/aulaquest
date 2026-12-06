package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.HttpServiceStackPort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConfiguredHttpServicePort;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.WebStackProperties;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.Capability;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class CompositionCapabilityWebStacksTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static final ObjectMapper JSON = new ObjectMapper();

    private static String json(CompositionCapabilitiesResponse response) throws Exception {
        return JSON.writeValueAsString(response);
    }

    @Test
    void withoutAWebStackSectionTheLegacyOutputIsByteForByteTheSame() throws Exception {
        CompositionCapabilityService legacy = new CompositionCapabilityService(definition -> Optional.empty(), LIMITS);
        WebStackAvailabilityService empty = new WebStackAvailabilityService(() -> null,
                definition -> Optional.empty(), new WebStackTemplateSources(id -> null, (r, c, o) -> List.of()),
                id -> null);
        CompositionCapabilityService withEmptySection = new CompositionCapabilityService(
                definition -> Optional.empty(), LIMITS, definition -> false, empty);

        CompositionCapabilitiesResponse before = legacy.capabilities();
        String expected = json(before);

        assertThat(json(withEmptySection.capabilities())).isEqualTo(expected);
        assertThat(expected).doesNotContain("web_stacks").contains("\"publication\":\"DISABLED_PENDING_SHARED_CONTRACT\"");
    }

    @Test
    void theWebStacksAreAddedWithoutChangingTheExistingMembers() throws Exception {
        WebStackAvailabilityService stacks = new WebStackAvailabilityService(
                () -> WebStackAvailabilityServiceTestSupport.contract(), definition -> Optional.empty(),
                new WebStackTemplateSources(id -> null, (r, c, o) -> List.of()), id -> null);
        CompositionCapabilitiesResponse legacy = new CompositionCapabilityService(definition -> Optional.empty(),
                LIMITS).capabilities();

        CompositionCapabilitiesResponse extended = new CompositionCapabilityService(definition -> Optional.empty(),
                LIMITS, definition -> false, stacks).capabilities();

        assertThat(extended.capabilities()).isEqualTo(legacy.capabilities());
        assertThat(extended.publication()).isEqualTo("DISABLED_PENDING_SHARED_CONTRACT");
        assertThat(extended.webStacks()).extracting(WebStack::stackId)
                .containsExactly("spring-boot", "spring-boot-jpa-h2", "aspnet-core", "aspnet-core-efcore-sqlite");
        assertThat(json(extended)).contains("\"web_stacks\":[{\"stack_id\":\"spring-boot\"")
                .contains("\"unavailable_reason\":\"STACK_NOT_ENABLED");
    }

    /**
     * End to end: the four stacks the bundled contract plans are the ones the deployed configuration pins, and
     * the toolchains of their technologies declare an HTTP port, so the catalog offers all four.
     */
    @Test
    void theFourPlannedStacksOfTheBundledContractAreAvailableInTheCapabilityResponse() throws Exception {
        MockEnvironment environment = shippedDeployment();
        WebStackProperties properties = Binder.get(environment)
                .bind("app.fullstack", WebStackProperties.class)
                .orElseThrow(() -> new IllegalStateException("app.fullstack is not bound"));
        WebStackContract contract = properties.contract(new DefaultResourceLoader());
        HttpServiceStackPort ports = new ConfiguredHttpServicePort(environment);
        WebStackAvailabilityService availability = new WebStackAvailabilityService(() -> contract,
                definition -> Optional.empty(),
                new WebStackTemplateSources(properties::settingsOf, (repository, commit, organization) -> List.of()),
                properties::settingsOf, CompositionCapabilityService.httpServiceOf(ports));
        CompositionCapabilityService capabilities = new CompositionCapabilityService(definition -> Optional.empty(),
                LIMITS, CompositionCapabilityService.httpServiceOf(ports), availability);

        CompositionCapabilitiesResponse response = capabilities.capabilities();

        assertThat(response.webStacks()).extracting(WebStack::stackId, WebStack::available, WebStack::unavailableReason)
                .containsExactly(tuple("spring-boot", true, null), tuple("spring-boot-jpa-h2", true, null),
                        tuple("aspnet-core", true, null), tuple("aspnet-core-efcore-sqlite", true, null));
        assertThat(capability(response, "java", ExecutionMode.HTTP_SERVICE).available()).isTrue();
        assertThat(capability(response, "csharp", ExecutionMode.HTTP_SERVICE).available()).isTrue();
        assertThat(capability(response, "javascript", ExecutionMode.HTTP_SERVICE).available()).isFalse();
    }

    private static Capability capability(CompositionCapabilitiesResponse response, String technologyId,
            ExecutionMode mode) {
        return response.capabilities().stream().filter(item -> item.technologyId().equals(technologyId)
                && item.function().equals(ExecutionFunction.BACKEND.name()) && item.mode().equals(mode.name()))
                .findFirst().orElseThrow();
    }

    /**
     * Reads the shipped defaults, not a copy: the test classpath shadows {@code application.properties} with its own.
     * Both files are read because the assessment stack settings live in the YAML one.
     * @return the environment of the deployed defaults, with no environment variable overriding them
     * @throws IOException when a shipped file cannot be read
     */
    private static MockEnvironment shippedDeployment() throws IOException {
        MockEnvironment environment = new MockEnvironment();
        environment.getPropertySources().addLast(new ResourcePropertySource("shippedApplicationProperties",
                new FileSystemResource("src/main/resources/application.properties")));
        for (PropertySource<?> source : new YamlPropertySourceLoader()
                .load("shipped-application", new FileSystemResource("src/main/resources/application.yml"))) {
            environment.getPropertySources().addLast(source);
        }
        return environment;
    }
}
