package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.OrganizationContextMissingException;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The organization of the caller comes only from {@code X-Organization-Id} and has no default; the
 * {@code organization_id} query is only compared with it (403 {@code organization-mismatch}, 400 when malformed).
 * Without the header a person gets the 404 of an unknown route and a service the 403
 * {@code organization-required}.
 */
class CallerOrganizationResolverTest {

    private static final String PATH = "/test/org";

    private MockMvc mockMvc;

    @RestController
    static class StubController {

        @GetMapping(PATH)
        public String organization(@CallerOrganization UUID organizationId,
                                   @org.springframework.web.bind.annotation.RequestParam(value = "organization_id",
                                           required = false) String fromQuery) {
            return organizationId.toString();
        }

        @GetMapping("/test/unknown-route")
        public void unknownRoute() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, PATH, "");
        }
    }

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new StubController())
                .setCustomArgumentResolvers(new CallerOrganizationResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("Un header valido entrega la organizacion del caller")
    void validHeader_isResolved() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_B.toString()))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo(TestOrganizations.ORG_B.toString());
    }

    @Test
    @DisplayName("La organizacion nunca sale de la query: el header manda y sin header no hay organizacion")
    void queryParameter_isNeverUsed() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .param("organization_id", TestOrganizations.ORG_B.toString()))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(404);
    }

    @ParameterizedTest(name = "[{index}] header \"{0}\"")
    @ValueSource(strings = {"", "   ", "not-a-uuid", "00000000-0000-4000-8000-00000000000"})
    @DisplayName("Un header en blanco o que no es UUID responde el 404 de ruta inexistente")
    void invalidHeader_answersRouteNotFound(String header) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.ORGANIZATION_ID, header))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(new ObjectMapper().readTree(response.getContentAsString()).path("type").asText())
                .isEqualTo("https://tpi.utn.frc/errors/route-not-found");
    }

    @Test
    @DisplayName("Sin header el cuerpo es identico al de una ruta inexistente")
    void missingHeader_bodyEqualsUnknownRouteBody() throws Exception {
        JsonNode missing = body(mockMvc.perform(get(PATH)).andReturn().getResponse());
        JsonNode unknown = body(mockMvc.perform(get("/test/unknown-route")).andReturn().getResponse());

        assertThat(missing).isEqualTo(unknown);
        assertThat(missing.path("code").asText()).isEqualTo("ROUTE_NOT_FOUND");
    }

    @Test
    @DisplayName("Un organization_id de la query igual al header pasa y el header sigue siendo la fuente")
    void queryEqualToHeader_passes() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .param("organization_id", TestOrganizations.ORG_A.toString()))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo(TestOrganizations.ORG_A.toString());
    }

    @Test
    @DisplayName("Un organization_id de la query distinto del header responde 403 organization-mismatch")
    void queryDifferentFromHeader_answersOrganizationMismatch() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .param("organization_id", TestOrganizations.ORG_B.toString()))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        JsonNode problem = new ObjectMapper().readTree(response.getContentAsString());
        assertThat(problem.path("type").asText()).isEqualTo("https://tpi.utn.frc/errors/organization-mismatch");
        assertThat(problem.path("status").asInt()).isEqualTo(403);
        assertThat(response.getContentAsString())
                .as("neither organization is echoed back")
                .doesNotContain(TestOrganizations.ORG_A.toString(), TestOrganizations.ORG_B.toString());
    }

    @Test
    @DisplayName("Una persona de la organizacion A con query de la B recibe el 403 y nunca datos de la B")
    void personOfAWithQueryOfB_isRefused() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .param("organization_id", TestOrganizations.ORG_B.toString()))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).doesNotContain(TestOrganizations.ORG_B.toString());
    }

    @ParameterizedTest(name = "[{index}] query \"{0}\"")
    @ValueSource(strings = {"not-a-uuid", "7e570000-0000-4000-8000-00000000000"})
    @DisplayName("Un organization_id malformado en la query responde 400")
    void malformedQuery_answersBadRequest(String query) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .param("organization_id", query))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(400);
    }

    @Test
    @DisplayName("Un organization_id en blanco en la query se trata como ausente")
    void blankQuery_isTreatedAsAbsent() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                        .param("organization_id", " "))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @ParameterizedTest(name = "[{index}] header \"{0}\"")
    @ValueSource(strings = {"", "   ", "not-a-uuid"})
    @DisplayName("Un servicio sin un header valido responde 403 organization-required, con o sin query")
    void serviceWithoutValidHeader_answersOrganizationRequired(String header) throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.ORGANIZATION_ID, header)
                        .param("organization_id", TestOrganizations.ORG_A.toString()))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(new ObjectMapper().readTree(response.getContentAsString()).path("type").asText())
                .isEqualTo("https://tpi.utn.frc/errors/organization-required");
    }

    @Test
    @DisplayName("Un servicio sin header ni query responde 403 organization-required")
    void serviceWithoutAnyOrganization_answersOrganizationRequired() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service"))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(new ObjectMapper().readTree(response.getContentAsString()).path("type").asText())
                .isEqualTo("https://tpi.utn.frc/errors/organization-required");
    }

    @Test
    @DisplayName("Un servicio con header valido recibe la organizacion del header")
    void serviceWithHeader_isResolved() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_B.toString()))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEqualTo(TestOrganizations.ORG_B.toString());
    }

    @Test
    @DisplayName("Una persona sin header sigue recibiendo el 404 de ruta inexistente, tambien con query")
    void personWithoutHeader_keepsRouteNotFound() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get(PATH)
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .param("organization_id", TestOrganizations.ORG_A.toString()))
                .andReturn().getResponse();

        assertThat(response.getStatus()).isEqualTo(404);
    }

    @Test
    @DisplayName("parse rechaza null con la excepcion de contexto de organizacion")
    void parse_rejectsNull() {
        assertThatThrownBy(() -> CallerOrganizationResolver.parse(null))
                .isInstanceOf(OrganizationContextMissingException.class);
    }

    /**
     * Reads a problem body without the fields that legitimately differ between two requests.
     */
    private static JsonNode body(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(404);
        com.fasterxml.jackson.databind.node.ObjectNode node =
                (com.fasterxml.jackson.databind.node.ObjectNode) new ObjectMapper()
                        .readTree(response.getContentAsString());
        node.remove("timestamp");
        node.remove("instance");
        return node;
    }
}
