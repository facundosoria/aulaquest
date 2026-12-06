package ar.edu.utn.frc.tup.p4.administration.services.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Fast resource contract check; never starts Spring or regenerates goldens. */
@Tag("unit")
@DisplayName("Committed administrative audit golden files")
class AuditGoldenFilesTest {

    /** Recorded offset of the second default-size window. */
    private static final int PAGE_OFFSET = 50;
    /** Parses JSON trees only, so application modules are not needed. */
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Requires every captured query and its complete page envelope.
     * @param name required golden basename
     * @throws IOException if a resource cannot be parsed
     */
    @ParameterizedTest(name = "{0}.json")
    @ValueSource(strings = {"default", "sort-entity_key-asc", "sort-entity_name-desc",
            "sort-event_type-asc", "sort-entity_type-desc", "filter-resource",
            "filter-eventType", "filter-from-to", "q-key", "q-name", "paging-offset-50"})
    @DisplayName("Every golden contains a recorded query and an audit page")
    void readGolden_requiredResource_containsQueryAndPage(String name) throws IOException {
        // GIVEN
        String path = "/audit/golden/" + name + ".json";
        try (InputStream input = AuditGoldenFilesTest.class.getResourceAsStream(path)) {
            assertThat(input).as("Missing frozen golden resource %s", path).isNotNull();

            // WHEN
            JsonNode golden = objectMapper.readTree(input);

            // THEN
            assertThat(golden.isObject()).isTrue();
            assertThat(golden.path("query").isObject()).isTrue();
            assertRecordedQuery(name, golden.path("query"));
            JsonNode page = golden.path("page");
            assertThat(page.isObject()).isTrue();
            assertThat(page.path("items").isArray()).isTrue();
            assertThat(page.path("total").isIntegralNumber()).isTrue();
            assertThat(page.path("total").asLong()).isGreaterThanOrEqualTo(page.path("items").size());
            assertThat(page.has("next_offset")).isTrue();
            assertThat(page.path("sort_applied").isBoolean()).isTrue();
        }
    }

    /**
     * Ensures a correctly named file did not accidentally capture defaults.
     * @param name golden basename
     * @param query recorded service input; query parameter names stay camelCase
     */
    private static void assertRecordedQuery(String name, JsonNode query) {
        if (name.startsWith("sort-")) {
            String expected = name.substring("sort-".length()).replace('-', ',');
            assertThat(query.path("sort").asText()).isEqualTo(expected);
        } else {
            switch (name) {
                case "filter-resource" ->
                        assertThat(query.path("resource").asText()).isEqualTo("org.golden.beta");
                case "filter-eventType" -> {
                    assertThat(query.path("eventType").isArray()).isTrue();
                    assertThat(query.path("eventType").size()).isEqualTo(1);
                    assertThat(query.path("eventType").get(0).asText())
                            .isEqualTo("PARAMETER_DEFINITION_CREATED");
                }
                case "filter-from-to" -> {
                    assertThat(query.path("from").isNull() || query.path("from").isMissingNode()).isFalse();
                    assertThat(query.path("to").isNull() || query.path("to").isMissingNode()).isFalse();
                }
                case "q-key" -> assertThat(query.path("q").asText()).isEqualTo("golden.gamma");
                case "q-name" -> assertThat(query.path("q").asText()).isEqualTo("ALPHA golden");
                case "paging-offset-50" -> assertThat(query.path("offset").asInt())
                        .isEqualTo(PAGE_OFFSET);
                default -> assertThat(query.path("sort").asText("")).isEmpty();
            }
        }
    }
}
