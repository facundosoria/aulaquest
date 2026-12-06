package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.ObjectMapper;

/**
 * Isolated unit test suite for boundary conditions and edge cases in
 * ProblemDetailsFactory.
 *
 * <p>Validates custom Retry-After precedence, stream writing to servlet
 * responses, contract parameter defaults, and request ID sanitization.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class ProblemDetailsFactoryEdgeCasesTest {

    private ObjectMapper objectMapper;
    private ProblemDetailsFactory factory;

    @BeforeEach
    void setUp() {
        objectMapper = mock(ObjectMapper.class);
        factory = new ProblemDetailsFactory(objectMapper);
    }

    @Test
    @DisplayName("entity prefers explicit non-blank upstream Retry-After header")
    void entityPrefersExplicitRetryAfterHeader() {
        HttpServletRequest request = mockRequest("/api/test");
        ProblemDetail problem = factory.create(
                HttpStatus.SERVICE_UNAVAILABLE,
                "dependency-unavailable",
                "Service Unavailable",
                "Downstream timeout",
                request,
                EngineErrorCode.SERVICE_UNAVAILABLE,
                Map.of(ProblemDetailsFactory.RETRY_AFTER_SECONDS, 10));

        ResponseEntity<ProblemDetail> response = factory.entity(problem, "30");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("30");
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    }

    @Test
    @DisplayName("entity falls back to params retryAfterSeconds when header is blank")
    void entityFallsBackToParamsWhenHeaderIsBlank() {
        HttpServletRequest request = mockRequest("/api/test");
        ProblemDetail problem = factory.create(
                HttpStatus.SERVICE_UNAVAILABLE,
                "dependency-unavailable",
                "Service Unavailable",
                "Downstream timeout",
                request,
                EngineErrorCode.SERVICE_UNAVAILABLE,
                Map.of(ProblemDetailsFactory.RETRY_AFTER_SECONDS, 15));

        ResponseEntity<ProblemDetail> response = factory.entity(problem, "   ");

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("15");
    }

    @Test
    @DisplayName("entity does not advertise Retry-After for non-503 statuses")
    void entityDoesNotAdvertiseRetryAfterForNon503() {
        HttpServletRequest request = mockRequest("/api/test");
        ProblemDetail problem = factory.create(
                HttpStatus.BAD_REQUEST,
                "invalid-argument",
                "Bad Request",
                "Validation failed",
                request,
                EngineErrorCode.BAD_REQUEST,
                Map.of(ProblemDetailsFactory.RETRY_AFTER_SECONDS, 60));

        ResponseEntity<ProblemDetail> response = factory.entity(problem);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
    }

    @Test
    @DisplayName("write serializes problem detail directly to servlet response stream")
    void writeSerializesToResponseStream() throws IOException {
        HttpServletRequest request = mockRequest("/api/protected");
        HttpServletResponse response = mock(HttpServletResponse.class);
        ServletOutputStream outputStream = mock(ServletOutputStream.class);
        when(response.getOutputStream()).thenReturn(outputStream);

        factory.write(
                response,
                request,
                HttpStatus.SERVICE_UNAVAILABLE,
                "downstream-timeout",
                "Gateway Timeout",
                "Upstream gateway unresponsive",
                EngineErrorCode.SERVICE_UNAVAILABLE);

        verify(response).setStatus(503);
        verify(response).setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        verify(response).setCharacterEncoding(StandardCharsets.UTF_8.name());
        verify(response).setHeader(HttpHeaders.RETRY_AFTER, "5");
        verify(objectMapper).writeValue(eq(outputStream), any(ProblemDetail.class));
    }

    @Test
    @DisplayName("write without explicit code defaults to status code mapping")
    void writeWithoutExplicitCodeDefaultsToStatusMapping() throws IOException {
        HttpServletRequest request = mockRequest("/api/auth");
        HttpServletResponse response = mock(HttpServletResponse.class);
        ServletOutputStream outputStream = mock(ServletOutputStream.class);
        when(response.getOutputStream()).thenReturn(outputStream);

        factory.write(
                response,
                request,
                HttpStatus.UNAUTHORIZED,
                "unauthorized",
                "Unauthorized",
                "Missing token");

        verify(response).setStatus(401);
        verify(response).setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        verify(objectMapper).writeValue(eq(outputStream), any(ProblemDetail.class));
    }

    @Test
    @DisplayName("contractParams preserves existing retryAfterSeconds for 503")
    void contractParamsPreservesExistingRetryAfterSeconds() {
        HttpServletRequest request = mockRequest("/api/custom");
        ProblemDetail problem = factory.create(
                HttpStatus.SERVICE_UNAVAILABLE,
                "custom-unavailable",
                "Unavailable",
                "Busy",
                request,
                EngineErrorCode.SERVICE_UNAVAILABLE,
                Map.of(ProblemDetailsFactory.RETRY_AFTER_SECONDS, 42));

        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) problem.getProperties()
                .get(ProblemDetailsFactory.PARAMS);

        assertThat(params).containsEntry(ProblemDetailsFactory.RETRY_AFTER_SECONDS, 42);
    }

    @Test
    @DisplayName("addRequestId accepts RFC-compliant request id patterns")
    void addRequestIdAcceptsCompliantPattern() {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.BAD_REQUEST);
        HttpServletRequest request = mockRequest("/api/query");
        when(request.getHeader(IdentityHeaders.REQUEST_ID))
                .thenReturn("req.trace-123_ABC:999");

        factory.addRequestId(problem, request);

        assertThat(problem.getProperties()).containsEntry("request_id", "req.trace-123_ABC:999");
    }

    private static HttpServletRequest mockRequest(String uri) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(uri);
        return request;
    }
}
