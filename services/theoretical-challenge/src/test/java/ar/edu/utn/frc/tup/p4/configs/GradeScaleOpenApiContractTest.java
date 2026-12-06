package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HU71 - El contrato publicado (el OpenAPI que se convierte en {@code swagger.json}) dice
 * lo que el front y el motor necesitan de la escala de nota: donde esta el campo, que
 * acepta, como se rechaza uno invalido, y que la nota al motor sigue
 * yendo sobre 100.
 *
 * <p>{@code PublishedContractTest} mantiene el archivo al dia (HU30); este test revisa lo que dice, asi un
 * cambio posterior no puede sacar la escala del contrato sin un test en rojo.</p>
 */
@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class GradeScaleOpenApiContractTest {

    private static final String DOCS = "/api/theoretical-challenge/public/v3/api-docs";

    @Autowired
    private WebApplicationContext context;

    private JsonNode api;
    private JsonNode schemas;

    @BeforeAll
    void readTheContract() throws Exception {
        final MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        final String body = mvc.perform(get(DOCS)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        api = JsonMapper.builder().build().readTree(body);
        schemas = api.at("/components/schemas");
    }

    /** El pedido acepta la escala como un entero opcional que por defecto es 100. */
    @Test
    @DisplayName("El pedido de composicion publica gradeScale opcional, entero y con 100 por defecto")
    void theCompositionRequestPublishesAnOptionalIntegerScaleDefaultingToAHundred() {
        final JsonNode scale = schemas.at("/ComposeContentRequest/properties/grade_scale");
        assertEquals("integer", scale.path("type").asText());
        assertEquals(100, scale.path("default").asInt());
        assertFalse(contains(schemas.at("/ComposeContentRequest/required"), "grade_scale"),
                "gradeScale tiene que ser opcional");
        assertTrue(scale.path("description").asText().contains("10 o 100"));
    }

    /**
     * Cada respuesta que devuelve la escala (#4756) la publica como entero.
     *
     * @param schema el esquema de la respuesta
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"ComposedContentResponse", "ContentSummaryResponse", "TeacherContentResponse",
        "StudentContentResponse", "AttemptResultResponse"})
    @DisplayName("Cada respuesta que devuelve la escala la publica como entero")
    void everyResponseThatReturnsTheScalePublishesIt(final String schema) {
        final JsonNode scale = schemas.at("/" + schema + "/properties/grade_scale");
        assertEquals("integer", scale.path("type").asText(), schema);
        assertTrue(scale.path("description").asText().contains("HU71"), schema);
    }

    /** La lectura de respaldo del motor conserva sus tres campos: la escala nunca llega al motor. */
    @Test
    @DisplayName("La lectura de respaldo del motor no publica la escala y dice que la nota va sobre 100")
    void theEngineBackupReadDoesNotPublishTheScale() {
        // HU54 suma la revision y su ultima rectificacion; la escala sigue sin viajar.
        assertEquals(Set.of("attempt_id", "audit_id", "grade_revision", "performed_by_user_id", "quality", "reason",
                        "rectified_at", "status"),
                new TreeSet<>(schemas.at("/AttemptCorrectionResponse/properties").propertyNames()));
        assertTrue(schemas.at("/AttemptCorrectionResponse/properties/quality/description").asText()
                .contains("sobre 100"));
        assertTrue(api.at("/paths/~1api~1theoretical-challenge~1attempts~1{attemptId}~1correction/get/description")
                .asText().contains("la escala no viaja al motor"));
    }

    /** El resultado del alumno dice que nota y puntajes van sobre 100 y que la escala es para mostrarlos. */
    @Test
    @DisplayName("El resultado del alumno dice que la nota y los puntajes van sobre 100")
    void theStudentResultSaysGradeAndPointsAreOverAHundred() {
        assertTrue(schemas.at("/AttemptResultResponse/properties/grade/description").asText().contains("sobre 100"));
        assertTrue(schemas.at("/AttemptResultItem/properties/points_possible/description").asText()
                .contains("sobre 100"));
        assertTrue(api.at("/paths/~1api~1theoretical-challenge~1attempts~1{attemptId}~1result/get/description")
                .asText().contains("grade_scale"));
    }

    /** La composicion documenta el 422 de una escala invalida, con su clave i18n. */
    @Test
    @DisplayName("La composicion documenta el 422 de una escala invalida con su clave i18n")
    void theCompositionDocumentsThe422OfAnInvalidScale() {
        final JsonNode responses = api.at("/paths/~1api~1theoretical-challenge~1contents/post/responses");
        assertTrue(responses.has("422"), "falta el 422");
        assertTrue(responses.at("/422/description").asText().contains("content.grade_scale.invalid"));
        assertTrue(responses.at("/400/description").asText().contains("grade_scale"));
    }

    private static boolean contains(final JsonNode array, final String value) {
        for (final JsonNode element : array) {
            if (value.equals(element.asText())) {
                return true;
            }
        }
        return false;
    }
}
