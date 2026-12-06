package ar.edu.utn.frc.tup.p4.config;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class GatewayIdentityFilterTest {

    private final GatewayIdentityFilter filter = new GatewayIdentityFilter("/api/practical-challenge");

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesUserWithRoles() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, "user-1");
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT, PROFESSOR");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getName()).isEqualTo("user-1");
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_STUDENT", "ROLE_PROFESSOR", "ROLE_PERSON");
        verify(chain).doFilter(request, response);
    }

    @Test
    void authenticatesServiceWithScopes() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "practical-challenge-service");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "MS, users.profile.read");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getName()).isEqualTo("practical-challenge-service");
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_MS", "users.profile.read");
        verify(chain).doFilter(request, response);
    }

    @Test
    void authenticatesAssessmentFromOnlyGatewayAssessmentHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/practical-challenge/assessment/sessions/session-1/batches");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, "attempt-23");
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.ingest,assessment.git");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getName()).isEqualTo("attempt-23");
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("assessment.ingest", "assessment.git");
        verify(chain).doFilter(request, response);
    }

    @Test
    void doesNotAuthenticateAssessmentIdentityOutsidePrivateAssessmentRoutes() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/api/practical-challenge/client/profile/user-1");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, "attempt-23");
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.git");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void userWithoutRolesStillHasTheTrustedPersonMarker() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, "user-2");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getName()).isEqualTo("user-2");
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority).containsExactly("ROLE_PERSON");
    }

    @Test
    void serviceWithoutScopesHasNoAuthorities() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "practical-challenge-service");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getName()).isEqualTo("practical-challenge-service");
        assertThat(auth.getAuthorities()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "   "})
    void doesNotAuthenticateAUserWithABlankId(String blankId) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, blankId);
        request.addHeader(IdentityHeaders.USER_ROLES, "PROFESSOR");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "   "})
    void doesNotAuthenticateAServiceWithABlankId(String blankId) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, blankId);
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "MS");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }

    @Test
    void doesNotAuthenticateAUserOrAServiceWithoutTheIdHeader() throws Exception {
        MockHttpServletRequest user = new MockHttpServletRequest();
        user.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        user.addHeader(IdentityHeaders.USER_ROLES, "PROFESSOR");
        MockHttpServletRequest service = new MockHttpServletRequest();
        service.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        service.addHeader(IdentityHeaders.SERVICE_SCOPES, "MS");

        filter.doFilter(user, new MockHttpServletResponse(), mock(FilterChain.class));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        filter.doFilter(service, new MockHttpServletResponse(), mock(FilterChain.class));
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void ignoresTheMsRoleWhenItComesFromAUser() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, "user-1");
        request.addHeader(IdentityHeaders.USER_ROLES, "PROFESSOR, MS");

        filter.doFilter(request, new MockHttpServletResponse(), mock(FilterChain.class));

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_PERSON", "ROLE_PROFESSOR");
    }

    @Test
    void ignoresRoleShapedScopesWhenTheyComeFromAService() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        request.addHeader(IdentityHeaders.SERVICE_ID, "engine-service");
        request.addHeader(IdentityHeaders.SERVICE_SCOPES, "MS, ROLE_STUDENT, ROLE_PROFESSOR, ROLE_MS, ROLE_PERSON, PERSON, users.profile.read");

        filter.doFilter(request, new MockHttpServletResponse(), mock(FilterChain.class));

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertThat(auth.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactlyInAnyOrder("ROLE_MS", "PERSON", "users.profile.read");
    }

    @Test
    void withoutHeadersDoesNotAuthenticateAndContinuesChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        verify(chain).doFilter(request, response);
    }
}
