package ar.edu.utn.frc.tup.p4.configs;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU30, tarea 5 - Las reglas de {@link CommonErrorResponses}, sobre un contrato armado a mano.
 *
 * <p>{@code PublishedContractTest} revisa el contrato real, que hoy no tiene todos los casos: ninguna
 * operacion llega sin respuestas, y ninguna tiene extensiones. Estos tests fijan lo que el customizer
 * tiene que hacer en esos casos tambien, para que un controller nuevo no los encuentre por primera vez
 * en produccion.</p>
 */
class CommonErrorResponsesTest {

    private static final String PUBLIC = "/api/theoretical-challenge/public";
    private static final String PRIVATE = "/api/theoretical-challenge/items";
    private static final String JSON = "application/problem+json";
    private static final String LEGACY_JSON = "application/json";
    private static final String ANY = "*/*";

    private CommonErrorResponses customizer;

    @BeforeEach
    void setUp() {
        customizer = new CommonErrorResponses(PUBLIC);
    }

    @Test
    @DisplayName("HU30 tarea 5: registra las cinco respuestas aunque el contrato no traiga components")
    void hu30Task5RegistersTheFiveResponsesWithoutComponents() {
        final OpenAPI api = new OpenAPI();

        customizer.customise(api);

        assertThat(api.getComponents().getResponses()).containsOnlyKeys(CommonErrorResponses.UNAUTHORIZED,
                CommonErrorResponses.FORBIDDEN, CommonErrorResponses.NOT_FOUND, CommonErrorResponses.CONFLICT,
                CommonErrorResponses.UNPROCESSABLE);
        api.getComponents().getResponses().values().forEach(response ->
                assertThat(response.getContent().get(JSON).getSchema().get$ref())
                        .isEqualTo(CommonErrorResponses.ERROR_SCHEMA));
    }

    @Test
    @DisplayName("HU30 tarea 5: cada ejemplo trae su codigo y la frase del codigo de HTTP")
    void hu30Task5EachExampleCarriesItsStatus() {
        final Map<String, Integer> expected = Map.of(
                CommonErrorResponses.UNAUTHORIZED, 401,
                CommonErrorResponses.FORBIDDEN, 403,
                CommonErrorResponses.NOT_FOUND, 404,
                CommonErrorResponses.CONFLICT, 409,
                CommonErrorResponses.UNPROCESSABLE, 422);

        CommonErrorResponses.commonResponses().forEach((name, response) -> {
            final Map<?, ?> example = (Map<?, ?>) response.getContent().get(JSON).getExample();
            assertThat(example.get("status")).as(name).isEqualTo(expected.get(name));
            assertThat((String) example.get("error")).as(name).isNotBlank();
            assertThat((String) example.get("message")).as(name).isNotBlank();
            assertThat(response.getDescription()).as(name).isNotBlank();
        });
    }

    @Test
    @DisplayName("HU30 tarea 5: una operacion privada sin 401 ni 403 los recibe por referencia")
    void hu30Task5APrivateOperationGetsBothSecurityErrors() {
        final Operation operation = operation(Map.of("200", ok()));

        customizer.customise(api(PRIVATE, operation));

        assertThat(operation.getResponses().get("401").get$ref())
                .isEqualTo(CommonErrorResponses.RESPONSES_REF + CommonErrorResponses.UNAUTHORIZED);
        assertThat(operation.getResponses().get("403").get$ref())
                .isEqualTo(CommonErrorResponses.RESPONSES_REF + CommonErrorResponses.FORBIDDEN);
    }

    @Test
    @DisplayName("HU30 tarea 5: un 403 propio se respeta, es mas preciso que el general")
    void hu30Task5AnOwnForbiddenIsKept() {
        final ApiResponse own = new ApiResponse().description("Quien llama no es el motor");
        final Operation operation = operation(Map.of("200", ok(), "403", own));

        customizer.customise(api(PRIVATE, operation));

        assertThat(operation.getResponses().get("403")).isSameAs(own);
        assertThat(operation.getResponses().get("401").get$ref()).isNotNull();
    }

    @Test
    @DisplayName("HU30 tarea 5: una ruta publica no recibe 401 ni 403, porque no pide identidad")
    void hu30Task5APublicOperationIsLeftAlone() {
        final Operation operation = operation(Map.of("200", ok()));

        customizer.customise(api(PUBLIC + "/ping", operation));

        assertThat(operation.getResponses()).containsOnlyKeys("200");
    }

    @Test
    @DisplayName("HU30 tarea 5: una operacion privada sin respuestas declaradas igual queda con 401 y 403")
    void hu30Task5AnOperationWithoutResponsesGetsThem() {
        final Operation operation = new Operation();

        customizer.customise(api(PRIVATE, operation));

        assertThat(operation.getResponses()).containsOnlyKeys("401", "403");
    }

    @Test
    @DisplayName("HU30 tarea 5: las respuestas quedan ordenadas por codigo, sin importar el orden de las anotaciones")
    void hu30Task5ResponsesAreSortedByCode() {
        final ApiResponses responses = new ApiResponses();
        responses.addApiResponse("409", error(JSON));
        responses.addApiResponse("200", ok());
        responses.addApiResponse("404", error(JSON));
        final Operation operation = new Operation().responses(responses);

        customizer.customise(api(PRIVATE, operation));

        assertThat(List.copyOf(operation.getResponses().keySet())).containsExactly("200", "401", "403", "404", "409");
    }

    @Test
    @DisplayName("HU30 tarea 5: reordenar no pierde las extensiones de las respuestas")
    void hu30Task5SortingKeepsTheExtensions() {
        final ApiResponses responses = new ApiResponses();
        responses.addApiResponse("200", ok());
        responses.addExtension("x-hu", "HU30");
        final Operation operation = new Operation().responses(responses);

        customizer.customise(api(PRIVATE, operation));

        assertThat(operation.getResponses().getExtensions()).containsEntry("x-hu", "HU30");
    }

    @Test
    @DisplayName("HU30 tarea 5: un 4xx con */* pasa a application/problem+json con el mismo esquema (issue #93)")
    void hu30Task5AWildcardClientErrorBecomesJson() {
        final ApiResponse notFound = error(ANY);
        final Operation operation = operation(Map.of("200", ok(), "404", notFound));

        customizer.customise(api(PRIVATE, operation));

        assertThat(notFound.getContent()).containsOnlyKeys(JSON);
        assertThat(notFound.getContent().get(JSON).getSchema().get$ref()).isEqualTo(CommonErrorResponses.ERROR_SCHEMA);
    }

    @Test
    @DisplayName("HU30 tarea 5: el */* de una respuesta exitosa no se toca: eso lo decide el controller")
    void hu30Task5AWildcardSuccessIsLeftAlone() {
        final ApiResponse success = new ApiResponse().description("ok")
                .content(new Content().addMediaType(ANY, new MediaType().schema(new Schema<>().type("string"))));
        final Operation operation = operation(Map.of("200", success));

        customizer.customise(api(PRIVATE, operation));

        assertThat(success.getContent()).containsOnlyKeys(ANY);
    }

    @Test
    @DisplayName("HU30 tarea 5: un 4xx que ya declara JSON no se duplica ni se pisa")
    void hu30Task5AnErrorThatAlreadyDeclaresJsonIsLeftAlone() {
        final ApiResponse conflict = error(JSON);
        conflict.getContent().addMediaType(ANY, new MediaType().schema(new Schema<>().type("string")));
        final Operation operation = operation(Map.of("409", conflict));

        customizer.customise(api(PRIVATE, operation));

        assertThat(conflict.getContent()).containsOnlyKeys(JSON, ANY);
        assertThat(conflict.getContent().get(JSON).getSchema().get$ref()).isEqualTo(CommonErrorResponses.ERROR_SCHEMA);
    }

    @Test
    @DisplayName("Issue #93: un 4xx que declaraba application/json pasa a application/problem+json")
    void issue93ALegacyJsonClientErrorBecomesProblemJson() {
        final ApiResponse conflict = error(LEGACY_JSON);
        final Operation operation = operation(Map.of("409", conflict));

        customizer.customise(api(PRIVATE, operation));

        assertThat(conflict.getContent()).containsOnlyKeys(JSON);
        assertThat(conflict.getContent().get(JSON).getSchema().get$ref()).isEqualTo(CommonErrorResponses.ERROR_SCHEMA);
    }

    @Test
    @DisplayName("HU30 tarea 5: un contrato sin paths solo recibe los componentes")
    void hu30Task5AContractWithoutPathsOnlyGetsTheComponents() {
        final OpenAPI api = new OpenAPI();

        customizer.customise(api);

        assertThat(api.getPaths()).isNull();
        assertThat(api.getComponents().getResponses()).hasSize(5);
    }

    // ---------------------------------------------------------------- apoyo

    private static OpenAPI api(final String path, final Operation operation) {
        return new OpenAPI().paths(new Paths().addPathItem(path, new PathItem().get(operation)));
    }

    private static Operation operation(final Map<String, ApiResponse> declared) {
        final ApiResponses responses = new ApiResponses();
        declared.forEach(responses::addApiResponse);
        return new Operation().responses(responses);
    }

    private static ApiResponse ok() {
        return new ApiResponse().description("ok");
    }

    private static ApiResponse error(final String mediaType) {
        return new ApiResponse().description("error").content(new Content()
                .addMediaType(mediaType, new MediaType().schema(new Schema<>().$ref(CommonErrorResponses.ERROR_SCHEMA))));
    }
}
