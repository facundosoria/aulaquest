package ar.edu.utn.frc.tup.p4.platform.config;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.ObjectMapper;

/** Tests the Gateway organization as the sole tenant context for HTTP routes. */
class OrganizationContextInterceptorTest {

    private static final String ORGANIZATION_ID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
    private static final String OTHER_ORGANIZATION_ID = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

    private final OrganizationContextInterceptor interceptor = new OrganizationContextInterceptor(
            new ProblemDetailsFactory(new ObjectMapper()),
            "/api/engine-challenge/public", "/api/engine-challenge", "/api/intentos");

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void requiresOrganizationHeaderOnTenantRoutes() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request("/api/engine-challenge/attempts/123"), response, new Object()))
                .isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(problemType(response)).isEqualTo("https://tpi.utn.frc/errors/organization-required");
    }

    @Test
    void comparesOptionalQueryOrganizationWithHeader() throws Exception {
        MockHttpServletRequest request = request("/api/engine-challenge/courses/1/attempts/open-count");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        request.setParameter("organization_id", ORGANIZATION_ID);

        assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), new Object())).isTrue();
    }

    @Test
    void rejectsQueryOrganizationMismatchAndMalformedValues() throws Exception {
        MockHttpServletRequest mismatch = request("/api/engine-challenge/courses/1/attempts/open-count");
        mismatch.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        mismatch.setParameter("organization_id", OTHER_ORGANIZATION_ID);
        MockHttpServletResponse mismatchResponse = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(mismatch, mismatchResponse, new Object())).isFalse();
        assertThat(mismatchResponse.getStatus()).isEqualTo(403);
        assertThat(problemType(mismatchResponse)).isEqualTo("https://tpi.utn.frc/errors/organization-mismatch");

        MockHttpServletRequest malformed = request("/api/engine-challenge/courses/1/attempts/open-count");
        malformed.addHeader(IdentityHeaders.ORGANIZATION_ID, ORGANIZATION_ID);
        malformed.setParameter("organization_id", "not-a-uuid");
        MockHttpServletResponse malformedResponse = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(malformed, malformedResponse, new Object())).isFalse();
        assertThat(malformedResponse.getStatus()).isEqualTo(400);
        assertThat(problemType(malformedResponse)).isEqualTo("https://tpi.utn.frc/errors/invalid-organization-id");
    }

    @Test
    void allowsPublicRoutesAndServiceCatalogReadsWithoutOrganization() throws Exception {
        MockHttpServletResponse publicResponse = new MockHttpServletResponse();
        assertThat(interceptor.preHandle(request("/api/engine-challenge/public/ping"),
                publicResponse, new Object())).isTrue();

        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                "catalog-service", null, java.util.List.of());
        authentication.setDetails(GatewayPrincipal.service((UUID) null));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        assertThat(interceptor.preHandle(request("/api/engine-challenge/challenges"),
                new MockHttpServletResponse(), new Object())).isTrue();
    }

    @Test
    void exemptsOnlyTheDirectPostCallbackFromTheAttemptRoutes() throws Exception {
        MockHttpServletRequest callback = request("/api/intentos/" + ORGANIZATION_ID + "/resultado");
        callback.setMethod("POST");
        assertThat(interceptor.preHandle(callback, new MockHttpServletResponse(), new Object())).isTrue();

        callback.setMethod("GET");
        assertThat(interceptor.preHandle(callback, new MockHttpServletResponse(), new Object())).isFalse();
        callback.setMethod("POST");
        callback.setRequestURI("/api/intentos/" + ORGANIZATION_ID + "/other/resultado");
        assertThat(interceptor.preHandle(callback, new MockHttpServletResponse(), new Object())).isFalse();
    }

    @Test
    void leavesNonTenantRoutesToTheSecurityFilterChain() throws Exception {
        for (String path : new String[]{"/autorizaciones/apertura", "/api/roadmap/courses/1",
                "/correccion/1", "/stubs/events"}) {
            assertThat(interceptor.preHandle(request(path), new MockHttpServletResponse(), new Object())).isTrue();
        }
        assertThat(interceptor.preHandle(request("/api/engine-challenge/challenges"),
                new MockHttpServletResponse(), new Object())).isFalse();
    }

    @Test
    void allowsTheOpenApiDocumentWithoutOrganization() throws Exception {
        assertThat(interceptor.preHandle(request("/v3/api-docs"),
                new MockHttpServletResponse(), new Object())).isTrue();
    }

    private static MockHttpServletRequest request(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        return request;
    }

    private static String problemType(MockHttpServletResponse response) throws Exception {
        return new ObjectMapper().readTree(response.getContentAsString()).path("type").asText();
    }
}
