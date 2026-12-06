package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * The exported contract must not depend on the order SpringDoc discovers things in: the customizer publishes the
 * responses of every operation by status code and the component schemas by name, so regenerating
 * {@code swagger.json} on another JVM or OS is a no-op.
 */
class SpringDocConfigStableOrderTest {

    private static final String LIST_PATH = "/api/market/stable-order";

    /**
     * Builds an OpenAPI with one GET and one POST whose responses and schemas come in the given order.
     *
     * @param statuses response keys of the GET and the POST, in discovery order
     * @param schemas  schema names, in discovery order
     * @return the OpenAPI document
     */
    private static OpenAPI document(List<String> statuses, List<String> schemas) {
        PathItem item = new PathItem().get(operation(statuses)).post(operation(statuses));
        Components components = new Components();
        schemas.forEach(name -> components.addSchemas(name, new ObjectSchema()));
        return new OpenAPI().paths(new Paths().addPathItem(LIST_PATH, item)).components(components);
    }

    private static Operation operation(List<String> statuses) {
        ApiResponses responses = new ApiResponses();
        statuses.forEach(status -> responses.addApiResponse(status, new ApiResponse().description(status)));
        return new Operation().responses(responses);
    }

    private static List<String> statusesOf(Operation operation) {
        return new ArrayList<>(operation.getResponses().keySet());
    }

    @Test
    @DisplayName("responses come out by status code, with default last, whatever the discovery order")
    void stableOrderCustomizer_shouldSortResponsesByStatusCode_whenDiscoveredInAnyOrder() {
        OpenAPI openApi = document(List.of("default", "500", "200", "404", "201", "400"), List.of());

        new SpringDocConfig().stableOrderCustomizer().customise(openApi);

        PathItem item = openApi.getPaths().get(LIST_PATH);
        assertThat(statusesOf(item.getGet())).containsExactly("200", "201", "400", "404", "500", "default");
        assertThat(statusesOf(item.getPost())).containsExactly("200", "201", "400", "404", "500", "default");
    }

    @Test
    @DisplayName("the sorted responses keep their content")
    void stableOrderCustomizer_shouldKeepTheResponses_whenSorting() {
        OpenAPI openApi = document(List.of("404", "200"), List.of());

        new SpringDocConfig().stableOrderCustomizer().customise(openApi);

        ApiResponses responses = openApi.getPaths().get(LIST_PATH).getGet().getResponses();
        assertThat(responses.get("200").getDescription()).isEqualTo("200");
        assertThat(responses.get("404").getDescription()).isEqualTo("404");
    }

    @Test
    @DisplayName("component schemas come out sorted by name whatever the order they were discovered in")
    void stableOrderCustomizer_shouldSortSchemas_whenDiscoveredInAnyOrder() {
        OpenAPI openApi = document(List.of("200"), List.of("Zeta", "alpha", "Mid", "Alpha"));

        new SpringDocConfig().stableOrderCustomizer().customise(openApi);

        assertThat(openApi.getComponents().getSchemas().keySet()).containsExactly("Alpha", "Mid", "Zeta", "alpha");
    }

    @Test
    @DisplayName("two discovery orders export the same responses and schemas order")
    void stableOrderCustomizer_shouldExportTheSameOrder_whenDiscoveryOrderDiffers() {
        OpenAPI first = document(List.of("200", "404", "default"), List.of("B", "A", "C"));
        OpenAPI second = document(List.of("default", "404", "200"), List.of("C", "B", "A"));
        SpringDocConfig config = new SpringDocConfig();

        config.stableOrderCustomizer().customise(first);
        config.stableOrderCustomizer().customise(second);

        assertThat(statusesOf(first.getPaths().get(LIST_PATH).getGet()))
                .containsExactlyElementsOf(statusesOf(second.getPaths().get(LIST_PATH).getGet()));
        assertThat(first.getComponents().getSchemas().keySet())
                .containsExactlyElementsOf(second.getComponents().getSchemas().keySet());
    }

    @Test
    @DisplayName("a document without paths, components or responses is left alone")
    void stableOrderCustomizer_shouldDoNothing_whenThereIsNothingToSort() {
        OpenAPI empty = new OpenAPI();
        PathItem noResponses = new PathItem().get(new Operation());
        OpenAPI withoutResponses = new OpenAPI().paths(new Paths().addPathItem(LIST_PATH, noResponses));

        assertThatCode(() -> {
            new SpringDocConfig().stableOrderCustomizer().customise(empty);
            new SpringDocConfig().stableOrderCustomizer().customise(withoutResponses);
        }).doesNotThrowAnyException();
        assertThat(empty.getPaths()).isNull();
        assertThat(noResponses.getGet().getResponses()).isNull();
    }
}
