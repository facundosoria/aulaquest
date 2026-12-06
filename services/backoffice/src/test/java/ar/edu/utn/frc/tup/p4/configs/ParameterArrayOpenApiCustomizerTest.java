package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

@DisplayName("ParameterArrayOpenApiCustomizer - both shapes of the parameter lists")
class ParameterArrayOpenApiCustomizerTest {

    private static final String SCHEMAS = "#/components/schemas/";
    private static final String JSON = "application/json";
    private static final String PATH = "/api/backoffice/parameters";

    private final ParameterArrayOpenApiCustomizer customizer = new ParameterArrayOpenApiCustomizer();

    @ParameterizedTest(name = "{0} -> oneOf array of {1} or the page")
    @CsvSource({
            "PageDtoParameterResponseDto, ParameterResponseDto",
            "PageDtoParameterHistoryResponseDto, ParameterHistoryResponseDto"
    })
    @DisplayName("customise - a GET answering a parameter page documents the array and the page")
    void customise_parameterPage_becomesOneOfArrayAndPage(String page, String item) {
        // GIVEN: the operation springdoc generates from the paginated method
        OpenAPI openApi = documentWith(new PathItem().get(okWith(new Schema<>().$ref(SCHEMAS + page))));

        // WHEN
        customizer.customise(openApi);

        // THEN: the transitional array first, then the envelope
        List<Schema> shapes = okSchema(openApi).getOneOf();
        assertEquals(2, shapes.size());
        ArraySchema array = assertInstanceOf(ArraySchema.class, shapes.get(0));
        assertEquals(SCHEMAS + item, array.getItems().get$ref());
        assertEquals(SCHEMAS + page, shapes.get(1).get$ref());
    }

    @Test
    @DisplayName("customise - a GET answering any other schema stays untouched")
    void customise_otherSchema_keepsIt() {
        // GIVEN: the LLM lists answer a page that is always paginated
        Schema<Object> other = new Schema<>().$ref(SCHEMAS + "PageDtoLlmModelDto");
        OpenAPI openApi = documentWith(new PathItem().get(okWith(other)));

        // WHEN
        customizer.customise(openApi);

        // THEN
        assertSame(other, okSchema(openApi));
    }

    @Test
    @DisplayName("customise - an inline 200 schema without $ref stays untouched")
    void customise_inlineSchemaWithoutRef_keepsItWithoutError() {
        // GIVEN: springdoc writes lists of strings and similar answers inline
        Schema<Object> inline = new Schema<>();
        inline.setType("string");
        OpenAPI openApi = documentWith(new PathItem().get(okWith(inline)));

        // WHEN
        customizer.customise(openApi);

        // THEN
        assertSame(inline, okSchema(openApi));
    }

    @Test
    @DisplayName("customise - paths without GET, responses, 200, content or schema are skipped")
    void customise_incompleteOperations_skipsThemWithoutError() {
        // GIVEN: every early exit of the walk
        Paths paths = new Paths();
        paths.addPathItem("/no-get", new PathItem());
        paths.addPathItem("/no-responses", new PathItem().get(new Operation()));
        paths.addPathItem("/no-ok", new PathItem().get(new Operation().responses(new ApiResponses())));
        paths.addPathItem("/no-content", new PathItem().get(new Operation()
                .responses(new ApiResponses().addApiResponse("200", new ApiResponse()))));
        paths.addPathItem("/no-schema", new PathItem().get(new Operation()
                .responses(new ApiResponses().addApiResponse("200",
                        new ApiResponse().content(new Content().addMediaType(JSON, new MediaType()))))));
        OpenAPI openApi = new OpenAPI().paths(paths);

        // WHEN
        customizer.customise(openApi);

        // THEN
        assertNull(paths.get("/no-schema").getGet().getResponses().get("200")
                .getContent().get(JSON).getSchema());
    }

    @Test
    @DisplayName("customise - a document without paths is left as is")
    void customise_noPaths_doesNothing() {
        // GIVEN
        OpenAPI openApi = new OpenAPI();

        // WHEN / THEN
        assertDoesNotThrow(() -> customizer.customise(openApi));
        assertNull(openApi.getPaths());
    }

    private static OpenAPI documentWith(PathItem item) {
        return new OpenAPI().paths(new Paths().addPathItem(PATH, item));
    }

    private static Operation okWith(Schema<?> schema) {
        return new Operation().responses(new ApiResponses().addApiResponse("200",
                new ApiResponse().content(new Content().addMediaType(JSON, new MediaType().schema(schema)))));
    }

    private static Schema<?> okSchema(OpenAPI openApi) {
        return openApi.getPaths().get(PATH).getGet().getResponses().get("200").getContent().get(JSON).getSchema();
    }
}
