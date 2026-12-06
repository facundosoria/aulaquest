package ar.edu.utn.frc.tup.p4.acceptance;

import ar.edu.utn.frc.tup.p4.authz.AuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.configs.RoleHeaderLegacyAuthorization;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The answers of the authz starter are Mercado's: a denied person gets the same complete 403 body the role check
 * gave, and a resource the guard hides gets the same complete 404 body as an unknown route (question 12 of
 * docs/identity-questions.md). The starter's own exceptions are raised from a test route, so the whole chain runs:
 * its final exception handler, the factory and the message converters of the application.
 */
@SpringBootTest
@Import(AuthzErrorBodyAcceptanceTest.DenialRoutes.class)
@DisplayName("authz-starter denials use Mercado's ErrorApi body")
class AuthzErrorBodyAcceptanceTest {

    private static final String BASE = "/api/market/test-authz";
    private static final String REQUEST_ID = "req-authz-body-1";
    private static final String USER_ID = "2f6c5c7e-4a63-4a0e-9d57-6a2c1f0f7a11";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ACCESS_DENIED_DETAIL =
            "Acceso denegado: permisos insuficientes para la operación solicitada.";
    private static final String UNKNOWN_ROUTE_DETAIL = "La ruta solicitada no existe.";

    @Autowired private WebApplicationContext context;
    @Autowired private AuthzProblemFactory problems;
    @Autowired private LegacyAuthorization legacy;
    @Autowired private AuthzProperties properties;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static MockHttpServletRequestBuilder asPerson(MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER_ID)
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.REQUEST_ID, REQUEST_ID);
    }

    private MvcResult call(String path) throws Exception {
        return mvc.perform(asPerson(get(path))).andReturn();
    }

    private static ObjectNode body(MvcResult result) throws Exception {
        return (ObjectNode) JSON.readTree(result.getResponse().getContentAsString());
    }

    private static ObjectNode withoutTheVolatile(ObjectNode body) {
        ObjectNode copy = body.deepCopy();
        copy.remove("timestamp");
        copy.remove("instance");
        return copy;
    }

    @Test
    @DisplayName("The application uses Mercado's factory and role decision, and authz.mode is off by default")
    void theApplicationOverridesTheStarterDefaults() {
        assertThat(problems).isInstanceOf(MarketAuthzProblemFactory.class);
        assertThat(legacy).isInstanceOf(RoleHeaderLegacyAuthorization.class);
        assertThat(properties.getMode()).isEqualTo(AuthzProperties.Mode.OFF);
    }

    @Test
    @DisplayName("A permission denial is the complete 403 access-denied body, member by member")
    void permissionDenialBody() throws Exception {
        MvcResult result = call(BASE + "/permission-denied");

        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
        ObjectNode body = body(result);
        assertThat(body.get("timestamp").asText()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
        body.remove("timestamp");
        assertThat(body).isEqualTo(JSON.readTree("""
                {
                  "type": "https://tpi.utn.frc/errors/access-denied",
                  "title": "Forbidden",
                  "status": 403,
                  "detail": "%1$s",
                  "instance": "%2$s/permission-denied",
                  "request_id": "%3$s",
                  "code": "FORBIDDEN",
                  "params": {},
                  "error": "Forbidden",
                  "message": "%1$s",
                  "errors": []
                }
                """.formatted(ACCESS_DENIED_DETAIL, BASE, REQUEST_ID)));
    }

    @Test
    @DisplayName("A permission denial equals the answer of the role check it replaces, apart from instant and path")
    void permissionDenialEqualsTheRoleDenial() throws Exception {
        MvcResult permission = call(BASE + "/permission-denied");
        MvcResult role = call(BASE + "/role-denied");

        assertThat(role.getResponse().getStatus()).isEqualTo(permission.getResponse().getStatus());
        assertThat(role.getResponse().getContentType()).isEqualTo(permission.getResponse().getContentType());
        assertThat(withoutTheVolatile(body(permission))).isEqualTo(withoutTheVolatile(body(role)));
        assertThat(body(role).get("instance").asText()).isEqualTo(BASE + "/role-denied");
    }

    @Test
    @DisplayName("A resource the guard hides is the complete 404 route-not-found body, member by member")
    void hiddenResourceBody() throws Exception {
        MvcResult result = call(BASE + "/resource-not-found");

        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
        ObjectNode body = body(result);
        body.remove("timestamp");
        assertThat(body).isEqualTo(JSON.readTree("""
                {
                  "type": "https://tpi.utn.frc/errors/route-not-found",
                  "title": "Not Found",
                  "status": 404,
                  "detail": "%1$s",
                  "instance": "%2$s/resource-not-found",
                  "request_id": "%3$s",
                  "code": "ROUTE_NOT_FOUND",
                  "params": {},
                  "error": "Not Found",
                  "message": "%1$s",
                  "errors": []
                }
                """.formatted(UNKNOWN_ROUTE_DETAIL, BASE, REQUEST_ID)));
    }

    @Test
    @DisplayName("A hidden resource equals an unknown route, so it does not reveal that the row exists")
    void hiddenResourceEqualsAnUnknownRoute() throws Exception {
        MvcResult hidden = call(BASE + "/resource-not-found");
        MvcResult unknown = call(BASE + "/no-such-route");

        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);
        assertThat(unknown.getResponse().getContentType()).isEqualTo(hidden.getResponse().getContentType());
        assertThat(withoutTheVolatile(body(hidden))).isEqualTo(withoutTheVolatile(body(unknown)));
    }

    @Test
    @DisplayName("Without a correlation id the body has no request_id, as in every other Mercado error")
    void bodyWithoutRequestId() throws Exception {
        MvcResult result = mvc.perform(get(BASE + "/permission-denied")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER_ID)
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .accept(MediaType.APPLICATION_JSON)).andReturn();

        JsonNode body = body(result);
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(body.has("request_id")).isFalse();
        assertThat(body.get("code").asText()).isEqualTo("FORBIDDEN");
    }

    /** Raises the exceptions the starter and the role check raise, so the real handlers answer. */
    @RestController
    @RequestMapping(BASE)
    static class DenialRoutes {

        @GetMapping("/permission-denied")
        String permissionDenied() {
            throw new PermissionDeniedException();
        }

        @GetMapping("/role-denied")
        String roleDenied() {
            throw new AccessDeniedException("role");
        }

        @GetMapping("/resource-not-found")
        String resourceNotFound() {
            throw new ResourceNotFoundException();
        }
    }
}
