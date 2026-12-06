package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A deployment that raises {@code app.composition.max-http-services} to 2 gets a challenge with two HTTP backends
 * that validates, publishes and is graded per component, and still refuses a third one, without a code change.
 */
class MultiServiceCompositionTest {

    /** The budget an operator sets with {@code COMPOSITION_MAX_HTTP_SERVICES=2}. */
    private static final CompositionLimits TWO_SERVICES = new CompositionLimits(6, 2, 4);

    private static final String TWO_BACKENDS = backends("api-a", "api-b");

    private static final String BOTH_SELECTED = """
            {
              "composition_version": 2,
              "selected_components": ["api-a", "api-b"],
              "components": [
                {"component_id": "api-a", "source_root": "components/api-a", "hidden_tests": [
                  {"id": "orders", "task": "test", "path": "tests/components/api-a/src/test/java/a/OrdersTest.java"}]},
                {"component_id": "api-b", "source_root": "components/api-b", "hidden_tests": [
                  {"id": "stock", "task": "test", "path": "tests/components/api-b/src/test/java/b/StockTest.java"}]}
              ]
            }
            """;

    private static CompositionValidationService validation() {
        CompositionCapabilityService capabilities = new CompositionCapabilityService(definition -> Optional.empty(),
                TWO_SERVICES, definition -> "java".equals(definition.id()));
        return new CompositionValidationService(capabilities, TWO_SERVICES);
    }

    private static String backends(String... ids) {
        StringBuilder components = new StringBuilder();
        for (String id : ids) {
            if (!components.isEmpty()) {
                components.append(',');
            }
            components.append("{\"id\":\"").append(id).append("\",\"technology_id\":\"java\",\"runtime_ref\":\"java\","
                    + "\"function\":\"BACKEND\",\"mode\":\"HTTP_SERVICE\",\"root\":\"components/").append(id)
                    .append("\",\"tasks\":[{\"id\":\"run\",\"kind\":\"RUN\"},{\"id\":\"test\",\"kind\":\"TEST\"}],"
                            + "\"depends_on\":[],\"tests\":[]}");
        }
        return "{\"composition_version\":2,\"catalog_version\":1,\"components\":[" + components + "]}";
    }

    @Test
    void twoSelectedHttpBackendsValidateAndPublishAtLimitTwo() {
        CompositionValidationResponse response = validation().validate(TWO_BACKENDS, BOTH_SELECTED);

        assertThat(response.diagnostics()).isEmpty();
        assertThat(response.status()).isEqualTo("VALID");
        assertThat(response.publishable()).isTrue();
    }

    @Test
    void theGradingContractDerivesOneEntryPerHttpBackend() {
        List<WorkspaceFile> testsBranch = List.of(
                new WorkspaceFile("tests/composition-evaluation.json", BOTH_SELECTED),
                new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH, "suites:\n"
                        + "  - id: orders\n    select: { classes: [a.OrdersTest] }\n"
                        + "  - id: stock\n    select: { classes: [b.StockTest] }\n"),
                new WorkspaceFile("tests/components/api-a/src/test/java/a/OrdersTest.java",
                        "package a; class OrdersTest {}"),
                new WorkspaceFile("tests/components/api-b/src/test/java/b/StockTest.java",
                        "package b; class StockTest {}"));

        assertThat(SuiteToComponentDerivation.mapping(testsBranch))
                .contains(Map.of("orders", "api-a", "stock", "api-b"));
    }

    @Test
    void aThirdHttpBackendOverLimitTwoIsStillRefusedOncePerService() {
        CompositionValidationResponse response = validation().validate(backends("api-a", "api-b", "api-c"), null);

        assertThat(response.publishable()).isFalse();
        assertThat(response.diagnostics()).filteredOn(item -> "STACK_MULTI_SERVICE_UNAVAILABLE".equals(item.code()))
                .extracting(CompositionDiagnostic::componentId).containsExactlyInAnyOrder("api-a", "api-b", "api-c");
    }
}
