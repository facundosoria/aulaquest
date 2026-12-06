package ar.edu.utn.frc.tup.p4.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class OrganizationRequestFilterTest {

    private static final String PRIVATE_PATH = "/api/practical-challenge";
    private static final String PUBLIC_PATH = "/api/practical-challenge/public";
    private static final UUID ORGANIZATION_A = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ORGANIZATION_B = UUID.fromString("22222222-2222-4222-8222-222222222222");

    private final OrganizationRequestFilter filter = new OrganizationRequestFilter(PRIVATE_PATH, PUBLIC_PATH);

    @Test
    void privateTenantRouteRequiresTheTrustedOrganizationHeader() throws Exception {
        MockHttpServletResponse response = filter("/api/practical-challenge/attempts/1", null, null);

        assertProblem(response, 403, "organization-required");
    }

    @Test
    void anonymousTenantRequestsReachSecurityAuthorizationWithoutAnOrganizationHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/practical-challenge/attempts/1");
        request.setRequestURI("/api/practical-challenge/attempts/1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken("test-key",
                "anonymousUser", java.util.List.of(() -> "ROLE_ANONYMOUS")));
        try {
            filter.doFilter(request, response, new MockFilterChain());
        } finally {
            SecurityContextHolder.clearContext();
        }

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEmpty();
    }

    @Test
    void matchingQueryIsComparedAndThenTheRequestContinues() throws Exception {
        MockHttpServletResponse response = filter("/api/practical-challenge/attempts/1", ORGANIZATION_A.toString(),
                ORGANIZATION_A.toString());

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEmpty();
    }

    @Test
    void mismatchedQueryCannotOverrideTheTrustedHeader() throws Exception {
        MockHttpServletResponse response = filter("/api/practical-challenge/attempts/1", ORGANIZATION_A.toString(),
                ORGANIZATION_B.toString());

        assertProblem(response, 403, "organization-mismatch");
    }

    @Test
    void malformedAndRepeatedQueryParametersAreBadRequests() throws Exception {
        MockHttpServletResponse malformed = filter("/api/practical-challenge/attempts/1",
                ORGANIZATION_A.toString(), "not-a-uuid");
        MockHttpServletResponse repeated = filterValues("/api/practical-challenge/attempts/1",
                ORGANIZATION_A.toString(), new String[] {ORGANIZATION_A.toString(), ORGANIZATION_A.toString()});

        assertProblem(malformed, 400, "malformed-query-parameter");
        assertProblem(repeated, 400, "malformed-query-parameter");
    }

    @Test
    void publicAndServiceOrglessRoutesAreExempt() throws Exception {
        MockHttpServletResponse publicResponse = filter(PUBLIC_PATH + "/ping", null, null);
        MockHttpServletResponse identityResponse = filter(PRIVATE_PATH + "/whoami", null, null);
        MockHttpServletResponse diagnosticsResponse = filter(PRIVATE_PATH + "/internal", null, null);

        assertThat(publicResponse.getStatus()).isEqualTo(200);
        assertThat(identityResponse.getStatus()).isEqualTo(200);
        assertThat(diagnosticsResponse.getStatus()).isEqualTo(200);
    }

    @Test
    void stackLayerBuildRoutesAreOrglessOnlyAtTheirExactPathPrefix() throws Exception {
        MockHttpServletResponse buildRoute = filterStackLayerBuilder(
                PRIVATE_PATH + "/stack-layer-builds/claim");
        MockHttpServletResponse lookalikeRoute = filterStackLayerBuilder(
                PRIVATE_PATH + "/stack-layer-builds-x/claim");

        assertThat(buildRoute.getStatus()).isEqualTo(200);
        assertThat(buildRoute.getContentAsString()).isEmpty();
        assertProblem(lookalikeRoute, 403, "organization-required");
    }

    @Test
    void anAuthenticatedAssessmentPrincipalOnItsRouteNeedsNoOrganizationHeader() throws Exception {
        MockHttpServletResponse response = filterIdentity(
                "/api/practical-challenge/assessment/attempts/attempt-1/submit",
                "assessment", "attempt-1", "assessment.submit", null);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentAsString()).isEmpty();
    }

    @Test
    void theAssessmentExemptionStaysInsidePrivateAssessmentRoutesAndValidatedAttemptIds() throws Exception {
        MockHttpServletResponse otherPrivateRoute = filterIdentity("/api/practical-challenge/attempts/1",
                "assessment", "attempt-1", "assessment.submit", null);
        MockHttpServletResponse missingAttempt = filterIdentity(
                "/api/practical-challenge/assessment/attempts/attempt-1/submit",
                "assessment", " ", "assessment.submit", null);
        MockHttpServletResponse userOnAssessmentRoute = filterIdentity(
                "/api/practical-challenge/assessment/attempts/attempt-1/submit",
                "user", null, null, null);
        MockHttpServletResponse serviceOnAssessmentRoute = filterIdentity(
                "/api/practical-challenge/assessment/attempts/attempt-1/submit",
                "service", null, null, null);

        assertProblem(otherPrivateRoute, 403, "organization-required");
        assertProblem(missingAttempt, 403, "organization-required");
        assertProblem(userOnAssessmentRoute, 403, "organization-required");
        assertProblem(serviceOnAssessmentRoute, 403, "organization-required");
    }

    @Test
    void theGatewayIdentityFilterRunsBeforeTheOrganizationGuardForAssessment() throws Exception {
        String path = "/api/practical-challenge/assessment/attempts/attempt-1/sql";
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, "attempt-1");
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.git");
        MockHttpServletResponse response = new MockHttpServletResponse();

        try {
            new GatewayIdentityFilter(PRIVATE_PATH).doFilter(request, response,
                    (forwarded, outgoing) -> filter.doFilter(forwarded, outgoing, new MockFilterChain()));
        } finally {
            SecurityContextHolder.clearContext();
        }

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void installationVerificationRequiresTheTrustedOrganizationHeader() throws Exception {
        MockHttpServletResponse missing = filter(
                PRIVATE_PATH + "/internal/github/app-installations/42", null, null);
        MockHttpServletResponse trusted = filter(
                PRIVATE_PATH + "/internal/github/app-installations/42", ORGANIZATION_A.toString(), null);

        assertProblem(missing, 403, "organization-required");
        assertThat(trusted.getStatus()).isEqualTo(200);
    }

    @Test
    void installationTokenMintRequiresTheTrustedOrganizationHeader() throws Exception {
        MockHttpServletResponse missing = filter(
                PRIVATE_PATH + "/workspace/github/installation-tokens", null, null);
        MockHttpServletResponse trusted = filter(
                PRIVATE_PATH + "/workspace/github/installation-tokens", ORGANIZATION_A.toString(), null);

        assertProblem(missing, 403, "organization-required");
        assertThat(trusted.getStatus()).isEqualTo(200);
    }

    private MockHttpServletResponse filterIdentity(String path, String principalType, String attemptId,
            String assessmentScopes, String organization) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, principalType);
        if (attemptId != null) {
            request.addHeader(IdentityHeaders.ATTEMPT_ID, attemptId);
        }
        if (assessmentScopes != null) {
            request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, assessmentScopes);
        }
        if (organization != null) {
            request.addHeader(IdentityHeaders.ORGANIZATION_ID, organization);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principalType + "-principal", null,
                        java.util.List.of()));
        try {
            filter.doFilter(request, response, new MockFilterChain());
        } finally {
            SecurityContextHolder.clearContext();
        }
        return response;
    }

    private MockHttpServletResponse filterStackLayerBuilder(String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
        request.setRequestURI(path);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "stack-layer-builder");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "MS");
        MockHttpServletResponse response = new MockHttpServletResponse();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("stack-layer-builder", null,
                        java.util.List.of(() -> "ROLE_MS")));
        try {
            filter.doFilter(request, response, new MockFilterChain());
        } finally {
            SecurityContextHolder.clearContext();
        }
        return response;
    }

    private MockHttpServletResponse filter(String path, String header, String query) throws Exception {
        return filterValues(path, header, query == null ? null : new String[] {query});
    }

    private MockHttpServletResponse filterValues(String path, String header, String[] queryValues) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRequestURI(path);
        if (header != null) {
            request.addHeader(IdentityHeaders.ORGANIZATION_ID, header);
        }
        if (queryValues != null) {
            request.setParameter("organization_id", queryValues);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated("test-user", null, java.util.List.of()));
        try {
            filter.doFilter(request, response, new MockFilterChain());
        } finally {
            SecurityContextHolder.clearContext();
        }
        return response;
    }

    private static void assertProblem(MockHttpServletResponse response, int status, String slug) throws Exception {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("https://tpi.utn.frc/errors/" + slug);
    }
}
