package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.CoursesUnavailableException;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.time.Clock;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Los errores que antes salian con el body por defecto de Spring, o como 500, salen en
 * el ErrorApi del resto del API con su status correcto. El handler generico no se come
 * los rechazos de la cadena de seguridad.
 */
@SpringBootTest
class ApiExceptionHandlerTest {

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

    private static MockHttpServletRequestBuilder asProfessor(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "b76ec63a-7200-57be-8d2b-3e8f7943ab96")
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }

    @Test
    @DisplayName("Un path variable mal formado se nombra en snake_case, como el resto de los campos del error")
    void malformedPathVariableIsNamedInSnakeCase() throws Exception {
        mvc.perform(asProfessor(get(ITEMS + "/no-es-un-numero")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("item_id: valor invalido"));
    }

    @Test
    @DisplayName("H-44: copiar sin ?cohortId= nombra el parametro que la ruta lee, cohortId, no cohort_id")
    void missingCohortIdIsNamedAsTheQueryReadsIt() throws Exception {
        mvc.perform(asProfessor(post(ITEMS + "/marketplace/1/copy")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("cohortId: es obligatorio"))
                .andExpect(jsonPath("$.errors[0].field").value("cohortId"));
    }

    @Test
    @DisplayName("Un query param con nombre explicito en snake_case se nombra tal cual lo lee la ruta, sin reescribirlo")
    void aQueryParamNamedInSnakeCaseIsNamedAsItIs() {
        final ErrorApi body = new ApiExceptionHandler(Clock.systemUTC(), new SimpleMeterRegistry())
                .missingInput(new MissingServletRequestParameterException("challenge_id", "UUID")).getBody();

        assertThat(body.getMessage()).isEqualTo("challenge_id: es obligatorio");
        assertThat(body.getErrors().getFirst().field()).isEqualTo("challenge_id");
    }

    @Test
    @DisplayName("Una restriccion de la base violada es 409, sin el detalle de la base ni afirmar concurrencia")
    void integrityViolationIsAConflictWithoutDatabaseDetail() throws Exception {
        doThrow(new DataIntegrityViolationException("insert violates foreign key constraint fk_item_audit_item"))
                .when(itemService).deleteItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString());

        mvc.perform(asProfessor(delete(ITEMS + "/7")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(not(containsString("fk_item_audit_item"))))
                .andExpect(jsonPath("$.message").value(not(containsString("al mismo tiempo"))));
    }

    @Test
    @DisplayName("HU23-CA2: Cursos sin responder es 503 en ErrorApi, con Retry-After y sin detalle interno")
    void coursesUnavailableIsA503WithRetryAfter() throws Exception {
        doThrow(new CoursesUnavailableException(Duration.ofSeconds(30),
                new ResourceAccessException("Read timed out for http://api-gateway:8080/api/course/secret-id")))
                .when(itemService).deleteItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString());

        mvc.perform(asProfessor(delete(ITEMS + "/7")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value(CoursesUnavailableException.MESSAGE))
                .andExpect(jsonPath("$.message").value(not(containsString("secret-id"))));
    }

    @Test
    @DisplayName("Una espera de bloqueo vencida es 409, reintentable")
    void lockTimeoutIsARetryableConflict() throws Exception {
        doThrow(new CannotAcquireLockException("canceling statement due to lock timeout"))
                .when(itemService).deleteItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString());

        mvc.perform(asProfessor(delete(ITEMS + "/7")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(containsString("reintenta")));
    }

    @Test
    @DisplayName("Un error no previsto es 500 en ErrorApi, sin el mensaje interno")
    void unexpectedErrorIsAGeneric500() throws Exception {
        when(itemService.getItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString())).thenThrow(new IllegalStateException("tabla items rota"));

        mvc.perform(asProfessor(get(ITEMS + "/7")))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Internal Server Error"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.message").value(not(containsString("tabla"))));
    }

    @Test
    @DisplayName("Un metodo que la ruta no acepta es 405 en ErrorApi")
    void unsupportedMethodIs405() throws Exception {
        mvc.perform(asProfessor(patch(ITEMS + "/7")))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")))
                .andExpect(jsonPath("$.status").value(405));
    }

    @Test
    @DisplayName("Un Accept que el endpoint no produce es 406, no 500")
    void notAcceptableKeepsItsStatus() throws Exception {
        when(itemService.getItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString())).thenReturn(ItemResponseDto.builder().itemId(7L).build());

        mvc.perform(asProfessor(get(ITEMS + "/7")).accept(MediaType.valueOf("text/csv")))
                .andExpect(status().isNotAcceptable());
    }

    @Test
    @DisplayName("Un error de Spring MVC con status propio lo conserva en ErrorApi (503, no 500)")
    void springMvcErrorKeepsItsStatus() throws Exception {
        when(itemService.getItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString())).thenThrow(new AsyncRequestTimeoutException());

        mvc.perform(asProfessor(get(ITEMS + "/7")))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value(containsString("reintenta")));
    }

    @Test
    @DisplayName("Un choque de bloqueo optimista es 409 reintentable")
    void optimisticLockingIsARetryableConflict() throws Exception {
        doThrow(new OptimisticLockingFailureException("row was updated by another transaction"))
                .when(itemService).deleteItem(eq(TestOrganizations.PRIMARY), anyLong(), anyString());

        mvc.perform(asProfessor(delete(ITEMS + "/7")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.message").value(containsString("al mismo tiempo")));
    }

    @Test
    @DisplayName("Un Content-Type que no es JSON es 415 en ErrorApi")
    void unsupportedMediaTypeIs415() throws Exception {
        mvc.perform(asProfessor(post(ITEMS)).contentType(MediaType.TEXT_PLAIN).content("no soy json"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415))
                .andExpect(jsonPath("$.message").value(containsString("application/json")));
    }

    @Test
    @DisplayName("Un ?type= que no es un tipo valido es 400 y nombra los tipos esperados")
    void invalidEnumParamIs400WithExpectedValues() throws Exception {
        mvc.perform(asProfessor(get(ITEMS)).param("type", "NO_EXISTE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("esperado uno de")));
    }

    @Test
    @DisplayName("El handler generico no convierte en 500 el 403 de @PreAuthorize")
    void preAuthorizeRejectionStaysA403() throws Exception {
        mvc.perform(get("/api/theoretical-challenge/contents")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, IdentityHeaders.PRINCIPAL_TYPE_USER)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.PRIMARY_HEADER).header(IdentityHeaders.USER_ID, "8236c937-25c0-5daa-a36a-882e53713fcf")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }
}
