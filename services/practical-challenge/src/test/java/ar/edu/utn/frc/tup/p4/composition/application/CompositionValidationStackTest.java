package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class CompositionValidationStackTest {

    private static final CompositionLimits LIMITS = new CompositionLimits(6);

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String SPRING = """
            {"composition_version": 2, "catalog_version": 1, "components": [
              {"id": "api", "technology_id": "java", "runtime_ref": "java", "function": "BACKEND",
               "mode": "HTTP_SERVICE", "root": "components/api",
               "tasks": [{"id": "run", "kind": "RUN"}, {"id": "test", "kind": "TEST"}],
               "depends_on": [], "tests": [], "stack_id": "STACK"}
            ]}
            """;

    private static CompositionValidationService service(Map<String, WebStackSettings> settings, boolean withContract) {
        WebStackAvailabilityService availability = withContract ? new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(settings::get, (repository, commit, organization) -> List.of()),
                settings::get) : null;
        return new CompositionValidationService(new CompositionCapabilityService(definition -> Optional.empty(),
                LIMITS, definition -> true, availability), LIMITS);
    }

    private static Map<String, WebStackSettings> springOn() {
        return Map.of("spring-boot", new WebStackSettings(true, "java21-spring", "org/t", SHA));
    }

    private static List<String> codes(CompositionValidationResponse response) {
        return response.diagnostics().stream().map(CompositionDiagnostic::code).toList();
    }

    @Test
    void aStackTheDeploymentDoesNotEnableBlocksPublicationButDoesNotRejectTheDraft() {
        CompositionValidationResponse response = service(Map.of(), true)
                .validate(SPRING.replace("STACK", "spring-boot"), null);

        assertThat(response.status()).isEqualTo("INVALID");
        assertThat(response.publishable()).isFalse();
        assertThat(codes(response)).contains("STACK_UNAVAILABLE");
        assertThat(response.compositionSha256()).isNotNull();
        assertThat(response.v1Projection().compatible()).isFalse();
        assertThat(response.v1Projection().reason()).contains("stack_id");
    }

    @Test
    void anEnabledStackLeavesNoStackDiagnostic() {
        CompositionValidationResponse response = service(springOn(), true)
                .validate(SPRING.replace("STACK", "spring-boot"), null);

        assertThat(codes(response)).noneMatch(code -> code.startsWith("STACK_"));
    }

    @Test
    void anUnknownStackAndAMalformedOneAreEachReportedOnce() {
        assertThat(codes(service(springOn(), true).validate(SPRING.replace("STACK", "quarkus"), null)))
                .contains("STACK_ID_UNKNOWN");
        assertThat(codes(service(springOn(), true).validate(SPRING.replace("STACK", "Not A Stack"), null)))
                .containsExactly("STACK_ID_INVALID");
    }

    @Test
    void withoutAContractAStackIdIsUnavailable() {
        assertThat(codes(service(Map.of(), false).validate(SPRING.replace("STACK", "spring-boot"), null)))
                .contains("STACK_UNAVAILABLE");
    }
}
