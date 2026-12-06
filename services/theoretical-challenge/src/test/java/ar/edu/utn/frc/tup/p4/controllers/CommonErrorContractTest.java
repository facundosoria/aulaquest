package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;

import static org.mockito.ArgumentMatchers.eq;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Issue #93: toda respuesta de error sale como {@code application/problem+json} con {@code code},
 * {@code params} y {@code errors}, y {@code message} conserva el formato de siempre (aditivo).
 */
@SpringBootTest
@DisplayName("Issue #93: contrato comun de errores")
class CommonErrorContractTest {

    private static final String ITEMS = "/api/theoretical-challenge/items";

    @Autowired
    private WebApplicationContext context;

    @MockitoBean
    private ItemService itemService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static MockHttpServletRequestBuilder as(final MockHttpServletRequestBuilder request, final String roles) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                .header(IdentityHeaders.USER_ROLES, roles);
    }

    @Test
    @DisplayName("Regla 9: el 401 de la seguridad tiene la misma forma, con UNAUTHENTICATED")
    void unauthenticatedHasTheCommonShape() throws Exception {
        mvc.perform(get(ITEMS))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("about:blank"))
                .andExpect(jsonPath("$.title").value("Unauthorized"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.instance").value(ITEMS))
                .andExpect(jsonPath("$.timestamp").value(endsWith("Z")))
                .andExpect(jsonPath("$.message").value("Falta la identidad de quien llama"))
                .andExpect(jsonPath("$.detail").value("Falta la identidad de quien llama"));
    }

    @Test
    @DisplayName("Regla 4 y 9 / HU112: el 403 de la seguridad es FORBIDDEN con params.reason=permission")
    void forbiddenFromSecurityHasTheCommonShape() throws Exception {
        mvc.perform(as(get(ITEMS), "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("FORBIDDEN"))
                .andExpect(jsonPath("$.params.reason").value("permission"))
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.message").value("No tenes permiso para esta operacion"));
    }

    @Test
    @DisplayName("Una ruta inexistente es ROUTE_NOT_FOUND")
    void unknownRouteIsRouteNotFound() throws Exception {
        mvc.perform(as(get("/api/theoretical-challenge/no-existe"), "PROFESSOR"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ROUTE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("no existe la ruta pedida"));
    }

    @Test
    @DisplayName("Regla 6: el 405 informa el metodo recibido y los permitidos en params")
    void methodNotAllowedCarriesTheMethod() throws Exception {
        mvc.perform(as(patch(ITEMS), "PROFESSOR"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.params.method").value("PATCH"))
                .andExpect(jsonPath("$.params.allowed").isArray());
    }

    @Test
    @DisplayName("Un body que no es JSON es 415 UNSUPPORTED_MEDIA_TYPE")
    void unsupportedMediaType() throws Exception {
        mvc.perform(as(post(ITEMS), "PROFESSOR").contentType(MediaType.TEXT_PLAIN).content("hola"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
    }

    @Test
    @DisplayName("Un JSON ilegible es BAD_REQUEST")
    void unreadableBodyIsBadRequest() throws Exception {
        mvc.perform(as(post(ITEMS), "PROFESSOR").contentType(MediaType.APPLICATION_JSON).content("{no es json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.errors").isEmpty());
    }

    @Test
    @DisplayName("Un parametro con tipo invalido es BAD_REQUEST con params.parameter, y message igual que antes")
    void typeMismatchNamesTheParameter() throws Exception {
        mvc.perform(as(get(ITEMS + "/no-es-un-numero"), "PROFESSOR"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.params.parameter").value("item_id"))
                .andExpect(jsonPath("$.message").value("item_id: valor invalido"));
    }

    @Test
    @DisplayName("Validacion: VALIDATION_ERROR con un errors[] por campo; message conserva 'campo: codigo'")
    void invalidBodyListsEachField() throws Exception {
        mvc.perform(as(post(ITEMS), "PROFESSOR").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors", not(hasSize(0))))
                .andExpect(jsonPath("$.errors[?(@.field == 'statement')].code").value("VALIDATION_REQUIRED"))
                .andExpect(jsonPath("$.errors[?(@.field == 'statement')].params.rule")
                        .value("item.statement.required"))
                .andExpect(jsonPath("$.message").value(containsString("statement: item.statement.required")));
    }

    @Test
    @DisplayName("CI-13: un tipo de pregunta diferido es 422 THEORY_ITEM_TYPE_DEFERRED y message sigue igual")
    void deferredTypeHasItsOwnCode() throws Exception {
        mvc.perform(as(post(ITEMS), "PROFESSOR").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"statement\":\"x\",\"type\":\"CONVERSATION\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("THEORY_ITEM_TYPE_DEFERRED"))
                .andExpect(jsonPath("$.params.type").value("CONVERSATION"))
                .andExpect(jsonPath("$.message").value("type: item.type.deferred"));
    }

    @Test
    @DisplayName("Un TheoryException sale con su code y sus params, y el message exacto que le dio el servicio")
    void theoryExceptionCarriesCodeAndParams() throws Exception {
        doThrow(new TheoryException(TheoryErrorCode.THEORY_ANONYMIZATION_RETENTION_NOT_MET,
                "student_ids: anonymization.retention_not_met; blocked: 2",
                Map.of("blocked", 2, "openAttempts", 1)))
                .when(itemService).deleteItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString());

        mvc.perform(as(delete(ITEMS + "/7"), "PROFESSOR"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("THEORY_ANONYMIZATION_RETENTION_NOT_MET"))
                .andExpect(jsonPath("$.params.blocked").value(2))
                .andExpect(jsonPath("$.params.openAttempts").value(1))
                .andExpect(jsonPath("$.message").value("student_ids: anonymization.retention_not_met; blocked: 2"));
    }

    @Test
    @DisplayName("Un rechazo sin codigo propio sale con el generico de su status, sin cambiar el message")
    void uncodedRejectionGetsTheGenericCode() throws Exception {
        doThrow(new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe la pregunta 7"))
                .when(itemService).deleteItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString());

        mvc.perform(as(delete(ITEMS + "/7"), "PROFESSOR"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("no existe la pregunta 7"));
    }

    @Test
    @DisplayName("Regla 5: Cursos caido es SERVICE_UNAVAILABLE con params.dependency y retryAfterSeconds")
    void coursesUnavailableNamesTheDependency() throws Exception {
        doThrow(new CoursesUnavailableException(Duration.ofSeconds(30), new IllegalStateException("interno")))
                .when(itemService).deleteItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString());

        mvc.perform(as(delete(ITEMS + "/7"), "PROFESSOR"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"))
                .andExpect(jsonPath("$.params.dependency").value("courses"))
                .andExpect(jsonPath("$.params.retryAfterSeconds").value(30));
    }

    @Test
    @DisplayName("Regla 9: una excepcion no prevista es INTERNAL_ERROR sin detalles internos")
    void unexpectedIsInternalError() throws Exception {
        doThrow(new IllegalStateException("clase interna com.x.Secreta")).when(itemService)
                .deleteItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString());

        mvc.perform(as(delete(ITEMS + "/7"), "PROFESSOR"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value(not(containsString("Secreta"))));
    }

    @Test
    @DisplayName("Regla 8: cada codigo del enum es un SCREAMING_SNAKE_CASE unico, con prefijo THEORY_ si es de negocio")
    void codesAreWellFormed() {
        final var names = new HashSet<String>();
        Arrays.stream(TheoryErrorCode.values()).forEach(code -> {
            assertThat(code.name()).matches("[A-Z]+(_[A-Z]+)*");
            assertThat(names.add(code.name())).isTrue();
        });
        assertThat(TheoryErrorCode.THEORY_CONTENT_POINTS_TOTAL_MISMATCH.status())
                .isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(TheoryErrorCode.genericFor(HttpStatus.GONE)).isEqualTo(TheoryErrorCode.BAD_REQUEST);
        assertThat(TheoryErrorCode.genericFor(HttpStatus.BAD_GATEWAY)).isEqualTo(TheoryErrorCode.INTERNAL_ERROR);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("Las reglas de pregunta pasan a un codigo compartido segun su sufijo; la regla viaja en params.rule")
    @CsvSource({
            "item.criterion.cloze.blanks_required,VALIDATION_REQUIRED",
            "item.payload.matching.pairs_min_size,VALIDATION_TOO_SHORT",
            "item.payload.multiple_choice.min_options,VALIDATION_TOO_SHORT",
            "item.reason.too_long,VALIDATION_TOO_LONG",
            "item.criterion.numeric.tolerance_negative,VALIDATION_OUT_OF_RANGE",
            "item.payload.ordering.position.min,VALIDATION_OUT_OF_RANGE",
            "item.payload.matching.pairs_duplicated,VALIDATION_DUPLICATE",
            "item.payload.colliding_keys,VALIDATION_DUPLICATE",
            "item.criterion.open_answer.criteria_key_repeated,VALIDATION_DUPLICATE",
            "item.criterion.open_answer.criteria_text_too_long,VALIDATION_TOO_LONG",
            "item.criterion.open_answer.criteria_name_required,VALIDATION_REQUIRED",
            "item.criterion.open_answer.criteria_must_be_array,VALIDATION_INVALID_FORMAT",
            "item.criterion.open_answer.criteria_weights_sum,VALIDATION_INVALID_VALUE",
            "item.payload.cloze.text_must_be_text,VALIDATION_INVALID_FORMAT",
            "item.payload.hotspot.invalid_coordinates,VALIDATION_INVALID_FORMAT",
            "item.criterion.cloze.formula_not_linear,VALIDATION_INVALID_VALUE",
            "item.payload.inconsistent,VALIDATION_INVALID_VALUE"
    })
    void questionRulesMapToSharedCodes(final String rule, final String expected) {
        assertThat(ValidationErrors.codeOfRule(rule)).isEqualTo(expected);
    }
}
