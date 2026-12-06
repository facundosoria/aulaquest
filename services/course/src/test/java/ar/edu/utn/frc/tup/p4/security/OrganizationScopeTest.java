package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.controllers.ApiExceptionHandler;
import ar.edu.utn.frc.tup.p4.controllers.ErrorTypes;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Unit tests for organization resolution from gateway identity headers. */
class OrganizationScopeTest {

    private static final UUID ORGANIZATION_A = UUID.fromString("00000000-0000-4000-8000-0000000000a1");
    private static final UUID ORGANIZATION_B = UUID.fromString("00000000-0000-4000-8000-0000000000b2");

    @BeforeEach
    void setUp() {
        OrganizationScope.setRequireContext(true);
        RequestContextHolder.resetRequestAttributes();
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        OrganizationScope.setRequireContext(false);
    }

    @Test
    void serviceHeaderWinsWhenQueryMatches() {
        MockHttpServletRequest request = serviceRequest();
        request.addHeader(OrganizationScope.HEADER, ORGANIZATION_A.toString());
        request.addParameter("organization_id", ORGANIZATION_A.toString());
        bind(request);

        assertEquals(ORGANIZATION_A, OrganizationScope.current());
    }

    @Test
    void serviceQueryMismatchReturnsOrganizationMismatchProblem() {
        MockHttpServletRequest request = serviceRequest();
        request.addHeader(OrganizationScope.HEADER, ORGANIZATION_A.toString());
        request.addParameter("organization_id", ORGANIZATION_B.toString());
        bind(request);

        OrganizationScopeException exception = assertThrows(OrganizationScopeException.class,
                OrganizationScope::current);
        ProblemDetail problem = new ApiExceptionHandler()
                .handleOrganizationScopeException(exception, request);

        assertEquals(HttpStatus.FORBIDDEN.value(), problem.getStatus());
        assertEquals(ErrorTypes.ORGANIZATION_MISMATCH, problem.getType());
    }

    @Test
    void serviceWithoutHeaderCannotUseQueryAsOrganization() {
        MockHttpServletRequest request = serviceRequest();
        request.addParameter("organization_id", ORGANIZATION_A.toString());
        bind(request);

        OrganizationScopeException exception = assertThrows(OrganizationScopeException.class,
                OrganizationScope::current);
        ProblemDetail problem = new ApiExceptionHandler()
                .handleOrganizationScopeException(exception, request);

        assertEquals(HttpStatus.FORBIDDEN.value(), problem.getStatus());
        assertEquals(ErrorTypes.ORGANIZATION_REQUIRED, problem.getType());
    }

    @Test
    void malformedServiceQueryIsBadRequest() {
        MockHttpServletRequest request = serviceRequest();
        request.addHeader(OrganizationScope.HEADER, ORGANIZATION_A.toString());
        request.addParameter("organization_id", "not-a-uuid");
        bind(request);

        ResponseStatusException exception = assertThrows(ResponseStatusException.class,
                OrganizationScope::current);

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
    }

    @Test
    void personOrganizationComesFromHeaderAndQueryDoesNotSelectAnotherOrganization() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/course/course-cohorts");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(OrganizationScope.HEADER, ORGANIZATION_A.toString());
        request.addParameter("organization_id", ORGANIZATION_B.toString());
        bind(request);

        assertEquals(ORGANIZATION_A, OrganizationScope.current());
    }

    @Test
    void missingRequestContextIsOrglessForInternalWork() {
        assertNull(OrganizationScope.current());
    }

    private MockHttpServletRequest serviceRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/course/course-cohorts");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        return request;
    }

    private void bind(MockHttpServletRequest request) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
