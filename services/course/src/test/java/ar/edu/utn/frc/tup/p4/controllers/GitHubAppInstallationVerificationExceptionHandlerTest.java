package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerificationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GitHubAppInstallationVerificationExceptionHandlerTest {

    private static final String CALLBACK_PATH =
            "/api/course/public/course-cohorts/git/installations/github/callback";

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private MockHttpServletRequest request;

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest("GET", CALLBACK_PATH);
    }

    @Test
    void keepsTerminalStatusAndMachineCode() {
        GitHubAppInstallationVerificationException exception = new GitHubAppInstallationVerificationException(
                HttpStatus.NOT_FOUND, "installation_not_found_for_app",
                "No se encontró una instalación de esta GitHub App para ese ID.", false);

        ResponseEntity<ProblemDetail> response = handler.handleGitHubAppInstallationVerification(exception, request);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(404, body.getStatus());
        assertEquals("installation_not_found_for_app", body.getProperties().get("code"));
        assertEquals("No se encontró una instalación de esta GitHub App para ese ID.", body.getDetail());
        assertEquals("No se encontró una instalación de esta GitHub App para ese ID.",
                body.getProperties().get("message"));
        assertNull(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void keepsTerminalTargetCodeWithoutRetryAfter() {
        GitHubAppInstallationVerificationException exception = new GitHubAppInstallationVerificationException(
                HttpStatus.valueOf(422), "installation_target_not_organization",
                "La instalación no pertenece a una organización.", false);

        ResponseEntity<ProblemDetail> response = handler.handleGitHubAppInstallationVerification(exception, request);

        assertEquals(422, response.getStatusCode().value());
        assertNotNull(response.getBody());
        assertEquals("installation_target_not_organization", response.getBody().getProperties().get("code"));
        assertNull(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void keepsRetryableAuthFailureOnBadGateway() {
        GitHubAppInstallationVerificationException exception = new GitHubAppInstallationVerificationException(
                HttpStatus.BAD_GATEWAY, "verification_service_auth_failed",
                "No se pudo autenticar el servicio de verificación.", true);

        ResponseEntity<ProblemDetail> response = handler.handleGitHubAppInstallationVerification(exception, request);

        assertEquals(HttpStatus.BAD_GATEWAY, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals("verification_service_auth_failed", response.getBody().getProperties().get("code"));
        assertNull(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void propagatesRetryAfterWhenRateLimited() {
        GitHubAppInstallationVerificationException exception = new GitHubAppInstallationVerificationException(
                HttpStatus.SERVICE_UNAVAILABLE, "github_rate_limited",
                "GitHub limitó temporalmente las verificaciones; reintentá más tarde.", true, "120");

        ResponseEntity<ProblemDetail> response = handler.handleGitHubAppInstallationVerification(exception, request);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("120", response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
        assertNotNull(response.getBody());
        assertEquals("github_rate_limited", response.getBody().getProperties().get("code"));
        assertEquals("GitHub limitó temporalmente las verificaciones; reintentá más tarde.",
                response.getBody().getDetail());
    }

    @Test
    void omitsRetryAfterWhenTheHeaderIsBlank() {
        GitHubAppInstallationVerificationException exception = new GitHubAppInstallationVerificationException(
                HttpStatus.SERVICE_UNAVAILABLE, "github_unavailable",
                "El servicio de verificación no está disponible; reintentá más tarde.", true, "  ");

        ResponseEntity<ProblemDetail> response = handler.handleGitHubAppInstallationVerification(exception, request);

        assertNull(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
    }

    @Test
    void replacesTheGenericStatusCodeWithTheVerificationCode() {
        GitHubAppInstallationVerificationException exception = new GitHubAppInstallationVerificationException(
                HttpStatus.BAD_REQUEST, "installation_id_invalid",
                "El identificador de instalación no es válido.", false);

        ResponseEntity<ProblemDetail> response = handler.handleGitHubAppInstallationVerification(exception, request);

        assertNotNull(response.getBody());
        assertEquals("installation_id_invalid", response.getBody().getProperties().get("code"));
        assertTrue(response.getBody().getType().toString().startsWith("https://tpi.utn.frc/errors/"));
    }
}
