package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.services.PracticalTechnologyCatalogService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** Each web stack reports the challenge types it does not admit, with the rules creation applies. */
class CompositionCapabilityStackTypesTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private static CompositionCapabilitiesResponse capabilities() {
        PracticalTechnologyCatalogService catalog = new PracticalTechnologyCatalogService(
                new ToolchainRegistry(List.of(new JavaToolchainModule()), ToolchainProperties.none()),
                SqlFeature.disabled());
        WebStackAvailabilityService stacks = new WebStackAvailabilityService(
                WebStackAvailabilityServiceTestSupport::contract, definition -> Optional.empty(),
                new WebStackTemplateSources(id -> null, (r, c, o) -> List.of()), id -> null);
        return new CompositionCapabilityService(definition -> Optional.empty(), new CompositionLimits(6),
                definition -> false, stacks, null,
                stack -> catalog.unsupportedTypesForStack(stack.stackId(),
                        TechnologyDefinitions.byId(stack.technologyId()).map(TechnologyDefinition::language)
                                .orElse(null), stack.persistence())).capabilities();
    }

    private static List<String> unsupported(String stackId) {
        return capabilities().webStacks().stream().filter(stack -> stack.stackId().equals(stackId))
                .map(WebStack::unsupportedChallengeTypes).findFirst().orElseThrow();
    }

    @Test
    void aspNetStacksAdmitNeitherBugFixingNorRefactoring() {
        for (String id : List.of("aspnet-core", "aspnet-core-efcore-sqlite")) {
            assertThat(unsupported(id)).as(id).contains("BUG_FIXING", "REFACTORING")
                    .doesNotContain("ALGORITHMS_WITH_AUTOMATIC_TESTS");
        }
    }

    @Test
    void springBootWithH2RefusesRefactoringOnly() {
        assertThat(unsupported("spring-boot-jpa-h2")).containsExactly("REFACTORING");
    }

    @Test
    void springBootWithoutPersistenceAdmitsEveryType() {
        assertThat(unsupported("spring-boot")).isEmpty();
    }

    @Test
    void theFieldIsAlwaysSerializedWithItsSnakeCaseName() throws Exception {
        JsonNode tree = JSON.readTree(JSON.writeValueAsString(capabilities()));

        for (JsonNode stack : tree.path("web_stacks")) {
            assertThat(stack.has("unsupported_challenge_types")).as(stack.path("stack_id").asText()).isTrue();
            assertThat(stack.path("unsupported_challenge_types").isArray()).isTrue();
        }
        JsonNode plain = tree.path("web_stacks").get(0);
        assertThat(plain.path("stack_id").asText()).isEqualTo("spring-boot");
        assertThat(plain.path("unsupported_challenge_types")).isEmpty();
    }
}
