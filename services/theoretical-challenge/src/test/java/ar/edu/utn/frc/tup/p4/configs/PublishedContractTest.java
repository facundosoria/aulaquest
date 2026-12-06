package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU30 - Publicacion del contrato OpenAPI.
 *
 * <p>Cubre las tareas y criterios de la HU que se pueden comprobar en el codigo:</p>
 * <ul>
 *   <li>Tarea 1: el {@code swagger.json} publicado tiene que ser el que genera el servicio. Antes
 *       {@code SpringDocConfigTest} lo sobreescribia en cada corrida y nunca fallaba: un contrato viejo
 *       se commiteaba sin que nadie lo notara. Ahora este test lo compara y falla con la lista de
 *       diferencias. Corre en {@code ./mvnw verify}, que es lo que corre el workflow de la catedra en los
 *       PR a {@code main} y {@code release/**}: asi el CI falla sin tocar {@code .github/workflows}
 *       (AGENTS.md §5.2 y §13).</li>
 *   <li>CA1: estan todos los endpoints de los controllers, y el contrato dice que cubre solo Desafios
 *       Teoricos (Encuestas es del tema Cursos, D9 y S11).</li>
 *   <li>CA2 (tarea 3): una correccion pendiente, con nota {@code null}, esta documentada como respuesta
 *       normal.</li>
 *   <li>Tarea 5: 401, 403, 404, 409 y 422 estan documentados con {@code ErrorApi}.</li>
 * </ul>
 *
 * <p>El CA3 (indicadores de encuestas) queda fuera de alcance de este servicio: no hay endpoints de
 * encuestas que documentar. Lo unico que se prueba es que el contrato lo dice.</p>
 *
 * <p>Para regenerar el archivo despues de un cambio intencional de la API:
 * {@code ./mvnw test -Dtest=PublishedContractTest -Dswagger.update=true}.</p>
 */
@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PublishedContractTest {

    /** La propiedad de sistema que pide reescribir el archivo en lugar de compararlo. */
    static final String UPDATE = "swagger.update";

    /** El contrato publicado: lo sirve GitHub Pages desde {@code main:/docs}. */
    static final Path PUBLISHED = Path.of("docs", "api_doc", "swagger.json");

    private static final String DOCS = "/api/theoretical-challenge/public/v3/api-docs";

    private static final String ERROR_API = "#/components/schemas/ErrorApi";

    private static final String RESULT = "/api/theoretical-challenge/attempts/{attemptId}/result";

    private static final String CORRECTION = "/api/theoretical-challenge/attempts/{attemptId}/correction";

    private static final String JSON = "application/problem+json";
    private static final String SUCCESS_JSON = "application/json";

    private static final Map<String, String> COMMON = Map.of(
            "401", CommonErrorResponses.UNAUTHORIZED,
            "403", CommonErrorResponses.FORBIDDEN,
            "404", CommonErrorResponses.NOT_FOUND,
            "409", CommonErrorResponses.CONFLICT,
            "422", CommonErrorResponses.UNPROCESSABLE);

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping mappings;

    @Value("${app.api.public-path}")
    private String publicPath;

    private String body;
    private JsonNode api;

    @BeforeAll
    void readTheContract() throws Exception {
        final MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        body = mvc.perform(get(DOCS)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        api = mapper.readTree(body);
    }

    @Test
    @DisplayName("API-01/03/04/05 y SEG-06: publicar limites, nulabilidad, requeridos y rechazos alcanzables")
    void auditBoundaryContractsAreExplicit() {
        final JsonNode schemas = api.path("components").path("schemas");
        assertTrue(schemas.path("ItemRequestDto").path("properties").path("statement").path("description")
                .asText().contains("10000"));
        assertTrue(schemas.path("ItemRequestDto").path("properties").path("payload").path("description")
                .asText().contains("262144"));
        for (String field : List.of("new_points", "teacher_response", "resolved_at")) {
            assertTrue(schemas.path("AppealResponse").path("properties").path(field).path("type")
                    .toString().contains("null"), field);
        }
        assertTrue(schemas.path("AttemptFinalizedResponse").path("properties").path("submission_datetime")
                .path("type").toString().contains("null"));
        for (String field : List.of("content_id", "question_id", "correction_ids", "mode")) {
            assertTrue(schemas.path("BulkRectifyRequest").path("required").toString().contains("\"" + field + "\""), field);
        }
        // D24 T-R4: una rubrica puede ser de solo texto, asi que criteria es opcional y puede venir vacia.
        final JsonNode savedRubric = schemas.path("SavedRubricRequest");
        assertFalse(savedRubric.path("required").toString().contains("\"criteria\""));
        assertFalse(savedRubric.path("properties").path("criteria").has("minItems"));
        assertEquals(10, savedRubric.path("properties").path("criteria").path("maxItems").asInt());
        assertTrue(savedRubric.path("properties").path("general_instructions").path("description").asText()
                .contains("library.rubric.content_required"));
        // OpenAPI 3.1 ignora nullable: el null que el servidor acepta se publica en el tipo.
        assertEquals("[\"array\",\"null\"]", savedRubric.path("properties").path("criteria").path("type").toString());
        assertEquals("[\"string\",\"null\"]",
                savedRubric.path("properties").path("general_instructions").path("type").toString());
        assertTrue(api.path("paths").path("/api/theoretical-challenge/items/impact-preview").path("post")
                .path("responses").has("400"));
        for (String path : List.of("/items", "/corrections/integrity", "/corrections/integrity/{evaluationId}",
                "/courses/{cohortId}/saved-criteria", "/courses/{cohortId}/saved-rubrics",
                "/contents/{contentId}/attempts", "/attempts/{attemptId}/teacher-review")) {
            final JsonNode response = api.path("paths").path("/api/theoretical-challenge" + path).path("get")
                    .path("responses").path("503");
            assertTrue(response.path("headers").has("Retry-After"), path);
            assertEquals(ERROR_API, response.path("content").path(JSON).path("schema").path("$ref").asText(), path);
        }
        final JsonNode integrity = api.path("paths").path("/api/theoretical-challenge/corrections/integrity")
                .path("get").path("responses");
        assertTrue(integrity.has("400") && integrity.has("404"));
    }

    // ---------------------------------------------------------------- tarea 1

    @Test
    @DisplayName("HU30 tarea 1: el swagger.json publicado es el que genera el servicio, o el build falla")
    void hu30Task1PublishedContractMatchesTheGeneratedOne() throws IOException {
        if (Boolean.getBoolean(UPDATE)) {
            write();
            return;
        }
        assertTrue(Files.exists(PUBLISHED), "No esta publicado " + PUBLISHED + ": regeneralo con -D" + UPDATE + "=true");
        final JsonNode published = mapper.readTree(Files.readString(PUBLISHED, StandardCharsets.UTF_8));
        final List<String> differences = ContractDiff.between(published, api);
        assertTrue(differences.isEmpty(), () -> ContractDiff.report(differences));
    }

    @Test
    @DisplayName("HU30 tarea 1: el comparador encuentra un endpoint nuevo, uno borrado y un cambio de valor")
    void hu30Task1TheComparisonFindsEveryKindOfDrift() {
        final JsonNode published = mapper.readTree("""
                {"paths":{"/a/{id}":{"get":{"summary":"viejo"}},"/b":{"post":{}}},"tags":["x","y"]}
                """);
        final JsonNode generated = mapper.readTree("""
                {"paths":{"/a/{id}":{"get":{"summary":"nuevo"}},"/c":{"get":{}}},"tags":["x"]}
                """);

        final List<String> differences = ContractDiff.between(published, generated);

        assertEquals(List.of(
                "/paths/~1a~1{id}/get/summary: cambio de \"viejo\" a \"nuevo\"",
                "/paths/~1b: esta publicado pero el servicio ya no lo genera",
                "/paths/~1c: lo genera el servicio pero no esta publicado",
                "/tags: tenia 2 elemento(s) y ahora tiene 1"), differences);
        assertTrue(ContractDiff.report(differences).contains("-D" + UPDATE + "=true"),
                "El mensaje tiene que decir como regenerar el archivo");
    }

    @Test
    @DisplayName("HU30 tarea 1: el orden de las claves y la sangria no son diferencias")
    void hu30Task1FormattingIsNotADifference() {
        final JsonNode compact = mapper.readTree("{\"a\":1,\"b\":{\"c\":[1,2]}}");
        final JsonNode indented = mapper.readTree("{\n  \"b\" : {\n    \"c\" : [ 1, 2 ]\n  },\n  \"a\" : 1\n}");

        assertTrue(ContractDiff.between(compact, indented).isEmpty());
        assertFalse(ContractDiff.between(compact, mapper.readTree("{\"a\":1,\"b\":{\"c\":[2,1]}}")).isEmpty(),
                "El orden de un arreglo si es una diferencia");
    }

    // ---------------------------------------------------------------- CA1

    @Test
    @DisplayName("HU30-CA1: cada endpoint de los controllers esta en el contrato publicado")
    void hu30Ca1EveryControllerEndpointIsInTheContract() {
        final Set<String> missing = new TreeSet<>();
        int endpoints = 0;
        for (final Map.Entry<RequestMappingInfo, HandlerMethod> mapping : mappings.getHandlerMethods().entrySet()) {
            if (!mapping.getValue().getBeanType().getPackageName().endsWith(".controllers")) {
                continue;
            }
            for (final String path : mapping.getKey().getPatternValues()) {
                for (final RequestMethod method : mapping.getKey().getMethodsCondition().getMethods()) {
                    endpoints++;
                    if (!api.path("paths").path(path).has(method.name().toLowerCase())) {
                        missing.add(method + " " + path);
                    }
                }
            }
        }

        assertTrue(endpoints > 0, "El test no encontro endpoints: cambio el paquete de los controllers?");
        assertTrue(missing.isEmpty(), () -> "Endpoints que no estan en el contrato: " + missing);
        assertEquals(endpoints, operationCount(), "El contrato tiene operaciones que ningun controller atiende");
    }

    @Test
    @DisplayName("HU30-CA1 y CA3: el contrato dice que cubre Desafios Teoricos y que Encuestas es de Cursos (D9, S11)")
    void hu30Ca1AndCa3TheContractStatesItsScope() {
        final String description = api.at("/info/description").asString("");

        assertTrue(description.contains("### Alcance (HU30)"));
        assertTrue(description.contains("Desafios Teoricos"));
        assertTrue(description.contains("Encuestas"));
        assertTrue(description.contains("(D9, S11)"));
        assertFalse(body.toLowerCase().contains("/survey"), "Este servicio no tiene endpoints de encuestas");
    }

    // ---------------------------------------------------------------- CA2

    @Test
    @DisplayName("HU30-CA2: grade y points_obtained aceptan null; un cliente generado no rechaza el intento pendiente")
    void hu30Ca2PendingGradeIsNullable() {
        final JsonNode schemas = api.at("/components/schemas");

        assertTrue(typesOf(schemas.at("/AttemptResultResponse/properties/grade")).contains("null"));
        assertTrue(typesOf(schemas.at("/AttemptResultResponse/properties/grade")).contains("number"));
        assertTrue(typesOf(schemas.at("/AttemptResultItem/properties/points_obtained")).contains("null"));
        assertTrue(typesOf(schemas.at("/AttemptResultResponse/properties/submitted_at")).contains("null"));
        assertTrue(typesOf(schemas.at("/AttemptResultResponse/properties/correction")).contains("null"));
        assertTrue(schemas.at("/AttemptResultResponse/properties/grade/description").asString("").contains("HU30-CA2"));
    }

    @Test
    @DisplayName("HU30-CA2: el resultado pendiente es un 200 con UNDER_REVIEW y grade null, documentado como normal")
    void hu30Ca2PendingResultIsANormalResponse() {
        final JsonNode ok = api.path("paths").path(RESULT).path("get").path("responses").path("200");
        final JsonNode pending = ok.at("/content/" + escape(SUCCESS_JSON) + "/examples/PENDING/value");

        assertTrue(ok.path("description").asString("").contains("HU30-CA2"));
        assertEquals("UNDER_REVIEW", pending.path("status").asString(""));
        assertTrue(pending.has("grade") && pending.path("grade").isNull(), "El ejemplo pendiente trae grade null");
        assertTrue(api.at("/components/schemas/AttemptResultResponse/properties/status/description").asString("")
                .contains("UNDER_REVIEW"));
        assertTrue(api.at("/info/description").asString("").contains("### Casos esperados que no son errores (HU30)"));
    }

    @Test
    @DisplayName("HU30-CA2: el 404 de /correction mientras no hay nota esta documentado como esperado")
    void hu30Ca2CorrectionNotFoundWhilePendingIsExpected() {
        final String description = api.path("paths").path(CORRECTION).path("get").path("responses")
                .path("404").path("description").asString("");

        assertTrue(description.contains("el intento no tiene nota"));
        assertTrue(description.contains("HU30-CA2"));
        assertTrue(description.contains("No es una falla"));
    }

    // ---------------------------------------------------------------- tarea 5

    @Test
    @DisplayName("HU30 tarea 5: 401, 403, 404, 409 y 422 son respuestas reutilizables con ErrorApi y un ejemplo")
    void hu30Task5CommonResponsesAreDeclaredOnce() {
        COMMON.forEach((code, name) -> {
            final JsonNode response = api.path("components").path("responses").path(name);
            final JsonNode json = response.path("content").path(JSON);

            assertFalse(response.isMissingNode(), "Falta components.responses." + name);
            assertFalse(response.path("description").asString("").isBlank(), name + " sin descripcion");
            assertEquals(ERROR_API, json.at("/schema/$ref").asString(""), name + " no usa ErrorApi");
            assertEquals(Integer.parseInt(code), json.at("/example/status").asInt(), name + " con otro status");
        });
    }

    @Test
    @DisplayName("HU30 tarea 5: toda operacion privada documenta 401 y 403; las publicas no")
    void hu30Task5EveryPrivateOperationDocumentsSecurityErrors() {
        final List<String> missing = new ArrayList<>();
        forEachOperation((path, method, operation) -> {
            final JsonNode responses = operation.path("responses");
            final boolean isPublic = path.startsWith(publicPath);
            for (final String code : List.of("401", "403")) {
                if (!isPublic && !responses.has(code)) {
                    missing.add(method + " " + path + " sin " + code);
                }
                if (isPublic && responses.has(code)) {
                    missing.add(method + " " + path + " es publica y documenta " + code);
                }
            }
        });

        assertTrue(missing.isEmpty(), () -> String.join("\n", missing));
    }

    @Test
    @DisplayName("HU30 tarea 5: todo 4xx documentado devuelve ErrorApi, propio o por referencia")
    void hu30Task5EveryClientErrorUsesErrorApi() {
        final List<String> wrong = new ArrayList<>();
        forEachOperation((path, method, operation) -> operation.path("responses").properties().forEach(entry -> {
            if (entry.getKey().startsWith("4") && !ERROR_API.equals(errorSchemaOf(entry.getValue()))) {
                wrong.add(method + " " + path + " " + entry.getKey());
            }
        }));

        assertTrue(wrong.isEmpty(), () -> "Errores sin ErrorApi:\n" + String.join("\n", wrong));
    }

    @Test
    @DisplayName("HU30 tarea 5: las respuestas de cada operacion salen ordenadas por codigo")
    void hu30Task5ResponsesAreSortedByCode() {
        forEachOperation((path, method, operation) -> {
            final List<String> codes = new ArrayList<>(operation.path("responses").propertyNames());
            final List<String> sorted = new ArrayList<>(new TreeSet<>(codes));
            if (!path.startsWith(publicPath)) {
                assertEquals(sorted, codes, method + " " + path);
            }
        });
    }

    @Test
    @DisplayName("HU30 tarea 5: ErrorApi describe sus campos y como leer message")
    void hu30Task5ErrorApiDescribesItsFields() {
        final JsonNode errorApi = api.at("/components/schemas/ErrorApi");

        assertFalse(errorApi.path("description").asString("").isBlank());
        for (final String field : List.of("type", "title", "status", "detail", "instance", "code", "params", "errors", "timestamp",
                "error", "message")) {
            assertFalse(errorApi.at("/properties/" + field + "/description").asString("").isBlank(), field);
        }
        assertTrue(errorApi.at("/properties/message/description").asString("").contains("snake_case"));
        assertTrue(errorApi.at("/properties/code/enum").isArray(), "ErrorApi.code sin el enum de codigos (issue #93)");
        assertTrue(errorApi.at("/properties/code/enum").toString().contains("THEORY_ATTEMPT_FORWARD_ONLY"));
        assertTrue(api.at("/info/description").asString("").contains("### Respuestas de error comunes (HU30)"));
    }

    // ---------------------------------------------------------------- apoyo

    /** Lo que hace una operacion en el recorrido. */
    @FunctionalInterface
    private interface OperationVisitor {
        void visit(String path, String method, JsonNode operation);
    }

    private void forEachOperation(final OperationVisitor visitor) {
        api.path("paths").properties().forEach(path -> path.getValue().properties()
                .forEach(method -> visitor.visit(path.getKey(), method.getKey().toUpperCase(), method.getValue())));
    }

    private int operationCount() {
        final int[] count = {0};
        forEachOperation((path, method, operation) -> count[0]++);
        return count[0];
    }

    /** El esquema del error, siguiendo el {@code $ref} a {@code components.responses} si lo hay. */
    private String errorSchemaOf(final JsonNode response) {
        JsonNode resolved = response;
        final String ref = response.path("$ref").asString("");
        if (ref.startsWith(CommonErrorResponses.RESPONSES_REF)) {
            resolved = api.path("components").path("responses").path(ref.substring(CommonErrorResponses.RESPONSES_REF.length()));
        }
        return resolved.path("content").path(JSON).at("/schema/$ref").asString("");
    }

    /** En OpenAPI 3.1 el tipo puede ser uno ({@code type: number}) o varios ({@code type: [number, null]}). */
    private static Set<String> typesOf(final JsonNode schema) {
        final Set<String> types = new TreeSet<>();
        final JsonNode type = schema.has("types") ? schema.path("types") : schema.path("type");
        if (type.isArray()) {
            type.forEach(value -> types.add(value.asString("")));
        } else if (!type.isMissingNode()) {
            types.add(type.asString(""));
        }
        return types;
    }

    private static String escape(final String key) {
        return key.replace("~", "~0").replace("/", "~1");
    }

    /**
     * Reescribe el archivo publicado con sangria y fin de linea {@code \n}.
     *
     * <p>Con sangria, el diff de un cambio de la API se puede revisar en el PR linea por linea; antes
     * el archivo era una sola linea y cualquier cambio la reemplazaba entera. El fin de linea es fijo para
     * que el archivo no cambie segun el sistema operativo de quien lo regenera.</p>
     */
    private void write() throws IOException {
        final DefaultPrettyPrinter printer = new DefaultPrettyPrinter()
                .withObjectIndenter(new DefaultIndenter("  ", "\n"))
                .withArrayIndenter(new DefaultIndenter("  ", "\n"));
        Files.createDirectories(PUBLISHED.getParent());
        Files.writeString(PUBLISHED, mapper.writer().with(printer).writeValueAsString(api) + "\n", StandardCharsets.UTF_8);
    }
}
