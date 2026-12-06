package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.staticanalysis.JavaStaticAnalyzer;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainProperties;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** The serialized wire keys of the technology catalog stay snake_case and keep the published shape. */
class TechnologyCatalogWireContractTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()),
            ToolchainProperties.none());

    @Test
    void technologyCatalogKeepsTheSnakeCaseWireKeys() {
        JsonNode json = MAPPER.valueToTree(new PracticalTechnologyCatalogService(registry, SqlFeature.disabled(),
                language -> List.of()).catalog());

        assertThat(fieldNames(json)).containsExactly("catalog_version", "technologies");
        assertThat(fieldNames(json.get("technologies").get(0))).containsExactly("id", "version", "technology",
                "framework", "runtime", "supported_roles", "execution_roles", "capabilities", "available",
                "availability_reason", "language", "display_name", "extensions", "default_file",
                "available_frontend_kinds", "evaluation", "challenge_types");
    }

    @Test
    void theEvaluationMetadataKeepsItsSnakeCaseWireKeys() {
        PracticalTechnologyCatalogService catalog = new PracticalTechnologyCatalogService(registry,
                SqlFeature.disabled(), language -> List.of());
        catalog.setRefactoringStaticAnalysis(new RefactoringStaticAnalysis(List.of(new JavaStaticAnalyzer())));
        JsonNode java = MAPPER.valueToTree(catalog.catalog()).get("technologies").get(0);

        assertThat(fieldNames(java.get("evaluation"))).containsExactly("applicable_dimensions",
                "available_style_checks", "default_style_checks", "refactoring");
        assertThat(fieldNames(java.get("evaluation").get("refactoring"))).containsExactly(
                "applicable_dimensions", "available_style_checks", "default_style_checks");
    }

    @Test
    void theChallengeTypeAvailabilityKeepsItsSnakeCaseWireKeys() {
        JsonNode java = MAPPER.valueToTree(new PracticalTechnologyCatalogService(registry, SqlFeature.disabled(),
                language -> List.of()).catalog()).get("technologies").get(0);

        assertThat(java.get("challenge_types")).isNotEmpty();
        assertThat(fieldNames(java.get("challenge_types").get(0))).containsExactly("challenge_type",
                "frontend_kind", "persistence_kind", "available", "availability_reason");
    }

    private static List<String> fieldNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        node.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
