package com.utn.tpi.roadmap.common.organization;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.common.web.RoadmapAuthzErrorResponder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests for the trusted organization header filter. */
class OrganizationContextFilterTest {

    /** Stable organization value for request assertions. */
    private static final UUID ORGANIZATION_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Another tenant, for mismatch assertions. */
    private static final UUID OTHER_ORGANIZATION_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");

    /** Ensures the thread-local is clean even when an assertion fails. */
    @AfterEach
    void clearsOrganizationContext() {
        assertThat(OrganizationContext.current()).isEmpty();
    }

    @Test
    void bindsAndClearsOrganizationForUserRequests() throws Exception {
        OrganizationContextFilter filter = filter();
        MockHttpServletRequest request = userRequest("/api/roadmap/courses");
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean boundInsideChain = new AtomicBoolean();

        filter.doFilter(request, response, (servletRequest, servletResponse) ->
                boundInsideChain.set(OrganizationContext.current().orElseThrow().equals(ORGANIZATION_ID)));

        assertThat(boundInsideChain).isTrue();
        assertThat(OrganizationContext.current()).isEmpty();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void rejectsAPersonWithoutOrganization() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(userRequest("/api/roadmap/courses"), response,
                (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isFalse();
        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getContentType()).contains("application/problem+json");
    }

    @Test
    void rejectsMalformedOrganizationHeaderOfAPerson() throws Exception {
        MockHttpServletRequest request = userRequest("/api/roadmap/courses");
        request.addHeader("X-Organization-Id", "not-a-uuid");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isFalse();
        assertThat(response.getStatus()).isEqualTo(404);
    }

    @Test
    void personQueryOrganizationNeverReplacesTheHeader() throws Exception {
        MockHttpServletRequest request = userRequest("/api/roadmap/courses");
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        request.setParameter("organization_id", OTHER_ORGANIZATION_ID.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean bound = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) ->
                bound.set(OrganizationContext.current().orElseThrow().equals(ORGANIZATION_ID)));

        assertThat(bound).isTrue();
    }

    @Test
    void bindsTheHeaderOrganizationOfAService() throws Exception {
        MockHttpServletRequest request = serviceRequest("/api/roadmap/courses");
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean bound = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) ->
                bound.set(OrganizationContext.current().orElseThrow().equals(ORGANIZATION_ID)));

        assertThat(bound).isTrue();
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void rejectsAServiceWithoutOrganizationHeader() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(serviceRequest("/api/roadmap/courses"), response,
                (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentType()).contains("application/problem+json");
        assertThat(response.getContentAsString())
                .contains("\"type\":\"https://tpi.utn.frc/errors/organization-required\"");
    }

    @Test
    void usesTheQueryWhenAServiceSendsNoHeader() throws Exception {
        MockHttpServletRequest request = serviceRequest("/api/roadmap/courses");
        request.setParameter("organization_id", ORGANIZATION_ID.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<UUID> bound = new AtomicReference<>();

        filter().doFilter(request, response, (servletRequest, servletResponse) ->
                bound.set(OrganizationContext.current().orElse(null)));

        assertThat(bound.get()).isEqualTo(ORGANIZATION_ID);
    }

    @Test
    void rejectsAMalformedQueryWhenAServiceSendsNoHeader() throws Exception {
        MockHttpServletRequest request = serviceRequest("/api/roadmap/courses");
        request.setParameter("organization_id", "not-a-uuid");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
    }

    @Test
    void personQueryWithoutHeaderStaysRejected() throws Exception {
        MockHttpServletRequest request = userRequest("/api/roadmap/courses");
        request.setParameter("organization_id", ORGANIZATION_ID.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isFalse();
        assertThat(response.getStatus()).isEqualTo(404);
    }

    @Test
    void rejectsAServiceQueryThatDiffersFromTheHeader() throws Exception {
        MockHttpServletRequest request = serviceRequest("/api/roadmap/courses");
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        request.setParameter("organization_id", OTHER_ORGANIZATION_ID.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString())
                .contains("\"type\":\"https://tpi.utn.frc/errors/organization-mismatch\"");
    }

    @Test
    void rejectsAMalformedServiceQuery() throws Exception {
        MockHttpServletRequest request = serviceRequest("/api/roadmap/courses");
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        request.setParameter("organization_id", "not-a-uuid");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
    }

    @Test
    void rejectsARepeatedServiceQuery() throws Exception {
        MockHttpServletRequest request = serviceRequest("/api/roadmap/courses");
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        request.setParameter("organization_id", ORGANIZATION_ID.toString(), ORGANIZATION_ID.toString());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isFalse();
        assertThat(response.getStatus()).isEqualTo(400);
    }

    @Test
    void acceptsAServiceQueryEqualToTheHeader() throws Exception {
        MockHttpServletRequest request = serviceRequest("/api/roadmap/courses");
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        request.setParameter("organization_id", ORGANIZATION_ID.toString().toUpperCase());
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(request, response, (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isTrue();
    }

    @Test
    void skipsActuatorAndDocumentationRoutesForServices() throws Exception {
        for (String path : new String[] {"/actuator/health", "/v3/api-docs/x", "/swagger-ui/index.html"}) {
            AtomicBoolean continued = new AtomicBoolean();
            filter().doFilter(serviceRequest(path), new MockHttpServletResponse(),
                    (servletRequest, servletResponse) -> continued.set(true));
            assertThat(continued).as(path).isTrue();
        }
    }

    @Test
    void skipsPublicRequests() throws Exception {
        MockHttpServletRequest request = userRequest("/api/roadmap/public/ping");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicBoolean continued = new AtomicBoolean();

        filter().doFilter(request, response,
                (servletRequest, servletResponse) -> continued.set(true));

        assertThat(continued).isTrue();
    }

    private static OrganizationContextFilter filter() {
        return new OrganizationContextFilter(new RoadmapAuthzErrorResponder(), new ObjectMapper());
    }

    private static MockHttpServletRequest serviceRequest(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(new MockServletContext());
        request.setRequestURI(path);
        request.addHeader("X-Principal-Type", "service");
        return request;
    }

    private static MockHttpServletRequest userRequest(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(new MockServletContext());
        request.setRequestURI(path);
        request.addHeader("X-Principal-Type", "user");
        return request;
    }
}
