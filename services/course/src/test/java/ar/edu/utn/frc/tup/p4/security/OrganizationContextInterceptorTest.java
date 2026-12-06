package ar.edu.utn.frc.tup.p4.security;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrganizationContextInterceptorTest {

    private OrganizationContextInterceptor interceptor;

    @BeforeEach
    void setUp() {
        OrganizationScope.setRequireContext(true);
        interceptor = new OrganizationContextInterceptor("/api/course/public", "/api/course");
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        OrganizationScope.setRequireContext(false);
    }

    @Test
    void tenantRouteRejectsServiceWithoutOrganizationBeforeInvokingHandler() {
        MockHttpServletRequest request = request("/api/course/enrollments", "service");
        MockHttpServletResponse response = new MockHttpServletResponse();
        bindRequest(request);

        assertThatThrownBy(() -> interceptor.preHandle(request, response, new Object()))
                .isInstanceOf(OrganizationScopeException.class)
                .extracting(exception -> ((OrganizationScopeException) exception).type())
                .isEqualTo(OrganizationScopeException.Type.REQUIRED);
    }

    @Test
    void tenantRouteRejectsAQueryThatConflictsWithTheServiceOrganization() {
        MockHttpServletRequest request = request("/api/course/enrollments", "service");
        request.addHeader(OrganizationScope.HEADER, "00000000-0000-4000-8000-0000000000a1");
        request.setParameter("organization_id", "00000000-0000-4000-8000-0000000000b2");
        MockHttpServletResponse response = new MockHttpServletResponse();
        bindRequest(request);

        assertThatThrownBy(() -> interceptor.preHandle(request, response, new Object()))
                .isInstanceOf(OrganizationScopeException.class)
                .extracting(exception -> ((OrganizationScopeException) exception).type())
                .isEqualTo(OrganizationScopeException.Type.MISMATCH);
    }

    @Test
    void publicAndDiagnosticRoutesDoNotRequireAnOrganization() throws Exception {
        assertOrganizationless("/api/course/public/attendance/claims");
        assertOrganizationless("/api/course/whoami");
        assertOrganizationless("/api/course/jwks-status");
        assertOrganizationless("/actuator/health");
        assertOrganizationless("/v3/api-docs");
    }

    private void assertOrganizationless(String path) throws Exception {
        MockHttpServletRequest request = request(path, "service");
        HttpServletResponse response = new MockHttpServletResponse();
        bindRequest(request);

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
    }

    private MockHttpServletRequest request(String path, String principalType) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, principalType);
        return request;
    }

    private void bindRequest(MockHttpServletRequest request) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
