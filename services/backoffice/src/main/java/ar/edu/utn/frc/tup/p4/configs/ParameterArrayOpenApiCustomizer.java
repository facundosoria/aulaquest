package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.ComposedSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Documents both shapes of the parameter lists in the generated OpenAPI.
 * The catalog and the history answer a bare array without page and size and
 * the paginated envelope with either of them. They are two handler methods
 * on the same path and verb, which springdoc folds into one operation, so the
 * array method is hidden and this customizer turns the 200 of the paginated
 * one into a oneOf of the array and the page.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor") // stateless: the default constructor is enough
public class ParameterArrayOpenApiCustomizer implements OpenApiCustomizer {

    /** Prefix of a reference to a component schema. */
    private static final String SCHEMAS = "#/components/schemas/";

    /** OpenAPI response code of a successful call. */
    private static final String HTTP_OK = "200";

    /** Page schema of each compatible list, mapped to its item schema. */
    private static final Map<String, String> ITEM_OF_PAGE = Map.of(
            SCHEMAS + "PageDtoParameterResponseDto", SCHEMAS + "ParameterResponseDto",
            SCHEMAS + "PageDtoParameterHistoryResponseDto", SCHEMAS + "ParameterHistoryResponseDto");

    /** Description of the transitional array shape. */
    private static final String ARRAY_DESCRIPTION =
            "Without page and size: every entry as a bare array (deprecated, transitional)";

    /** Description of the paginated shape. */
    private static final String PAGE_DESCRIPTION = "With page or size: one page of the list";

    /**
     * Replaces the 200 schema of every GET that answers a compatible page.
     * @param openApi the generated document
     */
    @Override
    public void customise(OpenAPI openApi) {
        if (openApi.getPaths() == null) {
            return;
        }
        for (PathItem path : openApi.getPaths().values()) {
            documentBothShapes(path.getGet());
        }
    }

    // A GET without a JSON 200 or with another schema stays untouched.
    private static void documentBothShapes(Operation get) {
        if (get == null || get.getResponses() == null) {
            return;
        }
        ApiResponse ok = get.getResponses().get(HTTP_OK);
        if (ok == null || ok.getContent() == null) {
            return;
        }
        for (MediaType media : ok.getContent().values()) {
            Schema<?> schema = media.getSchema();
            // Inline schemas have no $ref, and Map.of rejects a null lookup key
            if (schema == null || schema.get$ref() == null) {
                continue;
            }
            String itemRef = ITEM_OF_PAGE.get(schema.get$ref());
            if (itemRef != null) {
                media.setSchema(arrayOrPage(itemRef, schema.get$ref()));
            }
        }
    }

    // oneOf: the transitional bare array first, then the paginated envelope.
    private static Schema<Object> arrayOrPage(String itemRef, String pageRef) {
        ArraySchema array = new ArraySchema();
        array.setItems(new Schema<>().$ref(itemRef));
        array.setDescription(ARRAY_DESCRIPTION);
        Schema<Object> page = new Schema<>();
        page.set$ref(pageRef);
        page.setDescription(PAGE_DESCRIPTION);
        ComposedSchema shapes = new ComposedSchema();
        shapes.addOneOfItem(array);
        shapes.addOneOfItem(page);
        return shapes;
    }
}
