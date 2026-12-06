package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.BooleanSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * The exported contract must not depend on the reflection order of {@code JsonNode}: the customizer
 * publishes its properties sorted, so regenerating {@code swagger.json} on another JVM or OS is a no-op.
 */
class SpringDocConfigJsonNodeTest {

    private static final String JSON_NODE = "JsonNode";

    /**
     * Builds an OpenAPI whose {@code JsonNode} schema has its properties in the given order.
     *
     * @param names property names, in the order the reflection would emit them
     * @return the OpenAPI document
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static OpenAPI withJsonNode(String... names) {
        Map<String, Schema> properties = new LinkedHashMap<>();
        for (String name : names) {
            properties.put(name, new BooleanSchema());
        }
        Schema<Object> jsonNode = new ObjectSchema();
        jsonNode.setProperties(properties);
        return new OpenAPI().components(new Components().addSchemas(JSON_NODE, jsonNode));
    }

    @Test
    @DisplayName("JsonNode properties come out sorted whatever the order they were discovered in")
    void jsonNodeSchemaCustomizer_shouldSortProperties_whenDiscoveredInAnyOrder() {
        OpenAPI openApi = withJsonNode("textual", "array", "null", "float", "empty");

        new SpringDocConfig().jsonNodeSchemaCustomizer().customise(openApi);

        List<String> names = new ArrayList<>(openApi.getComponents().getSchemas().get(JSON_NODE).getProperties().keySet());
        assertThat(names).containsExactly("array", "empty", "float", "null", "textual");
    }

    @Test
    @DisplayName("two discovery orders of JsonNode export the same property order")
    void jsonNodeSchemaCustomizer_shouldExportTheSameOrder_whenDiscoveryOrderDiffers() {
        OpenAPI first = withJsonNode("long", "int", "short");
        OpenAPI second = withJsonNode("short", "long", "int");
        SpringDocConfig config = new SpringDocConfig();

        config.jsonNodeSchemaCustomizer().customise(first);
        config.jsonNodeSchemaCustomizer().customise(second);

        assertThat(first.getComponents().getSchemas().get(JSON_NODE).getProperties().keySet())
                .containsExactlyElementsOf(second.getComponents().getSchemas().get(JSON_NODE).getProperties().keySet());
    }

    @Test
    @DisplayName("a document without the JsonNode schema is left alone")
    void jsonNodeSchemaCustomizer_shouldDoNothing_whenThereIsNoJsonNodeSchema() {
        OpenAPI openApi = new OpenAPI().components(new Components());

        assertThatCode(() -> new SpringDocConfig().jsonNodeSchemaCustomizer().customise(openApi))
                .doesNotThrowAnyException();
        assertThat(openApi.getComponents().getSchemas()).isNull();
    }
}
