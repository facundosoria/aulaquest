package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.jobs.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.security.OrganizationScopeException;
import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GatewayDiagnosticsControllerTest {

    @Mock
    private JwksRefreshJob jwksRefreshJob;

    @Mock
    private UsersProfileClient usersProfileClient;

    @Mock
    private HttpServletRequest request;

    @Mock
    private Authentication authentication;

    private GatewayDiagnosticsController controller;

    @BeforeEach
    void setUp() {
        controller = new GatewayDiagnosticsController(jwksRefreshJob, usersProfileClient);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void usersProfileReturnsOkWhenClientSucceeds() {
        bindOrganization("user", TestOrganization.ID);
        Map<String, Object> profileData = Map.of("email", "usuario122@example.com", "name", "John");
        when(usersProfileClient.fetchProfile("user-123", TestOrganization.ID)).thenReturn(profileData);

        Map<String, Object> response = controller.usersProfile("user-123");

        assertThat(response.get("service")).isEqualTo("course-service");
        assertThat(response.get("result")).isEqualTo("ok");
        assertThat(response.get("profile")).isEqualTo(profileData);
    }

    @Test
    void usersProfileReturnsFailedMessageWhenClientThrowsException() {
        bindOrganization("user", TestOrganization.ID);
        when(usersProfileClient.fetchProfile("user-fail", TestOrganization.ID))
                .thenThrow(new RuntimeException("Connection timeout"));

        Map<String, Object> response = controller.usersProfile("user-fail");

        assertThat(response.get("service")).isEqualTo("course-service");
        assertThat(response.get("result")).isEqualTo("failed: RuntimeException");
        assertThat(response.get("profile")).isNull();
    }

    @Test
    void pingReturnsHeadersWithoutIdentityWhenNoAuthAndNoAuthorizationHeader() {
        when(request.getRequestURI()).thenReturn("/api/course/public/ping");
        when(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE)).thenReturn("anonymous");
        when(request.getHeader(IdentityHeaders.USER_ID)).thenReturn(null);
        when(request.getHeader(IdentityHeaders.USER_ROLES)).thenReturn(null);
        when(request.getHeader(IdentityHeaders.SERVICE_ID)).thenReturn(null);
        when(request.getHeader(IdentityHeaders.SERVICE_SCOPES)).thenReturn(null);
        when(request.getHeader(IdentityHeaders.REQUEST_ID)).thenReturn("req-1");
        when(request.getHeader("Authorization")).thenReturn(null);

        Map<String, Object> response = controller.ping(request);

        assertThat(response.get("service")).isEqualTo("course-service");
        assertThat(response.get("path")).isEqualTo("/api/course/public/ping");
        assertThat(response.get("principal")).isNull();
        assertThat(response.get("authorities")).isEqualTo(List.of());

        @SuppressWarnings("unchecked")
        Map<String, String> headers = (Map<String, String>) response.get("receivedHeaders");
        assertThat(headers.get(IdentityHeaders.PRINCIPAL_TYPE)).isEqualTo("anonymous");
        assertThat(headers.get("Authorization")).isNull();
    }

    @Test
    void whoamiReturnsHeadersAndAuthenticationDetailsWithPresentAuthHeader() {
        when(request.getRequestURI()).thenReturn("/api/course/whoami");
        when(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE)).thenReturn("user");
        when(request.getHeader(IdentityHeaders.USER_ID)).thenReturn("user-456");
        when(request.getHeader(IdentityHeaders.USER_ROLES)).thenReturn("ROLE_STUDENT");
        when(request.getHeader(IdentityHeaders.SERVICE_ID)).thenReturn(null);
        when(request.getHeader(IdentityHeaders.SERVICE_SCOPES)).thenReturn(null);
        when(request.getHeader(IdentityHeaders.REQUEST_ID)).thenReturn("req-2");
        when(request.getHeader("Authorization")).thenReturn("Bearer token-value");

        when(authentication.getName()).thenReturn("user-456");
        doReturn(List.of(
                new SimpleGrantedAuthority("ROLE_STUDENT"),
                new SimpleGrantedAuthority("course.read")
        )).when(authentication).getAuthorities();

        Map<String, Object> response = controller.whoami(request, authentication);

        assertThat(response.get("service")).isEqualTo("course-service");
        assertThat(response.get("path")).isEqualTo("/api/course/whoami");
        assertThat(response.get("principal")).isEqualTo("user-456");
        assertThat(response.get("authorities")).isEqualTo(List.of("ROLE_STUDENT", "course.read"));

        @SuppressWarnings("unchecked")
        Map<String, String> headers = (Map<String, String>) response.get("receivedHeaders");
        assertThat(headers.get(IdentityHeaders.USER_ID)).isEqualTo("user-456");
        assertThat(headers.get("Authorization")).isEqualTo("[presente, no expuesto]");
    }

    @Test
    void internalReturnsHeadersAndServiceAuthentication() {
        bindOrganization("service", TestOrganization.ID);
        when(request.getRequestURI()).thenReturn("/api/course/internal");
        when(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE)).thenReturn("service");
        when(request.getHeader(IdentityHeaders.SERVICE_ID)).thenReturn("catalog-service");
        when(request.getHeader(IdentityHeaders.SERVICE_SCOPES)).thenReturn("MS,course.enrollment.read");
        when(request.getHeader(IdentityHeaders.USER_ID)).thenReturn(null);
        when(request.getHeader(IdentityHeaders.USER_ROLES)).thenReturn(null);
        when(request.getHeader(IdentityHeaders.REQUEST_ID)).thenReturn("req-3");
        when(request.getHeader("Authorization")).thenReturn("Bearer svc-token");

        when(authentication.getName()).thenReturn("catalog-service");
        doReturn(List.of(
                new SimpleGrantedAuthority("ROLE_MS"),
                new SimpleGrantedAuthority("course.enrollment.read")
        )).when(authentication).getAuthorities();

        Map<String, Object> response = controller.internal(request, authentication);

        assertThat(response.get("service")).isEqualTo("course-service");
        assertThat(response.get("path")).isEqualTo("/api/course/internal");
        assertThat(response.get("principal")).isEqualTo("catalog-service");
        assertThat(response.get("authorities")).isEqualTo(List.of("ROLE_MS", "course.enrollment.read"));
    }

    @Test
    void internalRejectsAServiceRequestWithoutOrganization() {
        bindOrganization("service", null);

        org.junit.jupiter.api.Assertions.assertThrows(OrganizationScopeException.class,
                () -> controller.internal(request, authentication));
    }

    @Test
    void usersProfileRejectsARequestWithoutOrganizationBeforeReportingAnUpstreamFailure() {
        bindOrganization("user", null);

        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> controller.usersProfile("user-123"));
    }

    @Test
    void jwksStatusReturnsCurrentJobStatus() {
        JwksRefreshJob.Status status = new JwksRefreshJob.Status("ok", 2, List.of("kid1", "kid2"), "2026-10-19T12:00:00Z");
        when(jwksRefreshJob.currentStatus()).thenReturn(status);

        Map<String, Object> response = controller.jwksStatus();

        assertThat(response.get("service")).isEqualTo("course-service");
        assertThat(response.get("result")).isEqualTo("ok");
        assertThat(response.get("keys")).isEqualTo(2);
        assertThat(response.get("kids")).isEqualTo(List.of("kid1", "kid2"));
        assertThat(response.get("updatedAt")).isEqualTo("2026-10-19T12:00:00Z");
    }

    private void bindOrganization(String principalType, UUID organizationId) {
        MockHttpServletRequest incoming = new MockHttpServletRequest("GET", "/api/course/internal");
        incoming.addHeader(IdentityHeaders.PRINCIPAL_TYPE, principalType);
        if (organizationId != null) {
            incoming.addHeader(OrganizationScope.HEADER, organizationId.toString());
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));
    }
}
