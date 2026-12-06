package ar.edu.utn.frc.tup.p4.platform.diagnostics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/** Verifies that identity diagnostics are useful without leaking credentials. */
class GatewayDiagnosticsControllerTest {

    private final GatewayDiagnosticsController controller = new GatewayDiagnosticsController();

    @Test
    void masksAuthorizationAndReturnsPropagatedIdentityHeaders() {
        HttpServletRequest request = request("/api/private/whoami");
        when(request.getHeader(IdentityHeaders.USER_ID)).thenReturn("42");
        when(request.getHeader(IdentityHeaders.REQUEST_ID)).thenReturn("req-123");
        when(request.getHeader("Authorization")).thenReturn("Bearer secret-token");
        var authentication = new UsernamePasswordAuthenticationToken(
                "student-42", null,
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT")));

        Map<String, Object> response = controller.whoami(request, authentication);

        assertThat(response).containsEntry("service", "engine-challenge-service")
                .containsEntry("path", "/api/private/whoami")
                .containsEntry("principal", "student-42");
        @SuppressWarnings("unchecked")
        Map<String, String> headers = (Map<String, String>) response.get("received_headers");
        assertThat(headers).containsEntry(IdentityHeaders.USER_ID, "42")
                .containsEntry(IdentityHeaders.REQUEST_ID, "req-123")
                .containsEntry("Authorization", "[present, not exposed]")
                .doesNotContainValue("Bearer secret-token");
    }

    @Test
    void returnsEmptyAuthoritiesWhenAuthenticationIsUnavailable() {
        HttpServletRequest request = request("/api/private/whoami");

        Map<String, Object> response = controller.whoami(request, null);

        assertThat(response).containsEntry("principal", null)
                .containsEntry("authorities", List.of());
    }

    @Test
    void sortsAuthoritiesForStableDiagnosticOutput() {
        HttpServletRequest request = request("/api/private/internal");
        var authentication = new UsernamePasswordAuthenticationToken(
                "service", null, List.of(
                        new SimpleGrantedAuthority("engine-challenge.ping.read"),
                        new SimpleGrantedAuthority("ROLE_MS")));

        Map<String, Object> response = controller.internal(request, authentication);

        assertThat(response.get("authorities")).isEqualTo(List.of(
                "ROLE_MS", "engine-challenge.ping.read"));
    }

    private HttpServletRequest request(String uri) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(uri);
        return request;
    }
}
