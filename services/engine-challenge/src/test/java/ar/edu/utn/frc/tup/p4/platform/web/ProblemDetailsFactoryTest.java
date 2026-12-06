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
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.mockito.ArgumentCaptor;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.ObjectMapper;

/** Verifies the shared RFC 9457 response contract. */
class ProblemDetailsFactoryTest {

    private final ProblemDetailsFactory factory =
            new ProblemDetailsFactory(mock(ObjectMapper.class));

    @Test
    void createsStableProblemUrisAndPropagatesAValidRequestId() {
        HttpServletRequest request = request("/api/challenges/42", "req_42:test");

        ProblemDetail problem = factory.create(
                HttpStatus.NOT_FOUND,
                "challenge-not-found",
                "Challenge not found",
                "The requested challenge does not exist.",
                request);

        assertThat(problem.getStatus()).isEqualTo(404);
        assertThat(problem.getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/challenge-not-found");
        assertThat(problem.getInstance().toString()).isEqualTo("/api/challenges/42");
        assertThat(problem.getProperties()).containsEntry("request_id", "req_42:test");
    }

    @Test
    void rejectsUnsafeOrOversizedRequestIds() {
        String oversized = "x".repeat(129);

        assertThat(factory.create(
                HttpStatus.BAD_REQUEST, "invalid", "Invalid", "Rejected",
                request("/api/challenges", "contains spaces")).getProperties())
                .doesNotContainKey("request_id");
        assertThat(factory.create(
                HttpStatus.BAD_REQUEST, "invalid", "Invalid", "Rejected",
                request("/api/challenges", oversized)).getProperties())
                .doesNotContainKey("request_id");
    }

    @Test
    void advertisesRetryOnlyForTemporaryUnavailability() {
        var unavailable = factory.response(
                HttpStatus.SERVICE_UNAVAILABLE,
                "dependency-unavailable",
                "Dependency unavailable",
                "Try again later.",
                request("/api/challenges", null));
        var conflict = factory.response(
                HttpStatus.CONFLICT,
                "conflict",
                "Conflict",
                "The operation conflicts with current state.",
                request("/api/challenges", null));

        assertThat(unavailable.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(unavailable.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(conflict.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
    }

    // --- Common error contract (issue #270) ---------------------------------------------------

    @Test
    void everyProblemCarriesTheFourContractMembers() {
        ProblemDetail problem = factory.create(HttpStatus.CONFLICT, "conflict", "Conflict", "Rejected",
                request("/api/challenges", null));

        assertThat(problem.getProperties()).containsKeys("code", "params", "errors", "timestamp");
    }

    @Test
    void withoutAnExplicitCodeTheProblemCarriesTheGenericCodeOfItsStatus() {
        ProblemDetail problem = factory.create(HttpStatus.FORBIDDEN, "access-denied", "Access denied",
                "No permission", request("/api/challenges", null));

        assertThat(problem.getProperties()).containsEntry("code", "FORBIDDEN");
    }

    @Test
    void anUnauthorizedProblemIsUnauthenticated() {
        ProblemDetail problem = factory.create(HttpStatus.UNAUTHORIZED, "not-authenticated", "Not authenticated",
                "Identity required", request("/api/challenges", null));

        assertThat(problem.getProperties()).containsEntry("code", "UNAUTHENTICATED");
    }

    @Test
    void anExplicitCodeIsWrittenByItsName() {
        ProblemDetail problem = factory.create(HttpStatus.CONFLICT, "attempts-exhausted", "Conflict",
                "No attempts left", request("/api/intentos", null),
                EngineErrorCode.ENGINE_ATTEMPTS_EXHAUSTED, Map.of());

        assertThat(problem.getProperties()).containsEntry("code", "ENGINE_ATTEMPTS_EXHAUSTED");
    }

    @Test
    void theTypeSlugStaysTheSameWhenACodeIsAdded() {
        ProblemDetail problem = factory.create(HttpStatus.CONFLICT, "attempts-exhausted", "Conflict",
                "No attempts left", request("/api/intentos", null),
                EngineErrorCode.ENGINE_ATTEMPTS_EXHAUSTED, Map.of());

        assertThat(problem.getType().toString()).isEqualTo("https://tpi.utn.frc/errors/attempts-exhausted");
        assertThat(problem.getDetail()).isEqualTo("No attempts left");
    }

    @Test
    void paramsAreAnEmptyObjectWhenTheMessageHasNoVariableData() {
        ProblemDetail problem = factory.create(HttpStatus.CONFLICT, "conflict", "Conflict", "Rejected",
                request("/api/challenges", null));

        assertThat(params(problem)).isEmpty();
    }

    @Test
    void paramsKeepTheVariableDataTheCallerNamed() {
        ProblemDetail problem = factory.create(HttpStatus.BAD_GATEWAY, "accounting-reservation-invalid",
                "Bad Gateway", "Invalid answer", request("/api/intentos", null),
                EngineErrorCode.BAD_GATEWAY, Map.of("dependency", "accounting"));

        assertThat(params(problem))
                .containsExactlyEntriesOf(Map.of("dependency", "accounting"));
    }

    @Test
    void theCallerParamsAreCopiedNotShared() {
        Map<String, Object> callerParams = new HashMap<>(Map.of("dependency", "roadmap"));
        ProblemDetail problem = factory.create(HttpStatus.BAD_GATEWAY, "bad-gateway", "Bad Gateway", "Invalid",
                request("/api/intentos", null), EngineErrorCode.BAD_GATEWAY, callerParams);

        callerParams.put("dependency", "changed");

        assertThat(params(problem)).containsEntry("dependency", "roadmap");
    }

    @Test
    void anUnavailableDependencyAdvertisesItsRetryDelayAsAParameter() {
        ProblemDetail problem = factory.create(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "Service Unavailable", "Try later", request("/api/intentos", null),
                EngineErrorCode.SERVICE_UNAVAILABLE, Map.of("dependency", "roadmap"));

        assertThat(params(problem))
                .containsEntry("dependency", "roadmap")
                .containsEntry("retryAfterSeconds", 5);
    }

    @Test
    void aCallerRetryDelayIsNotOverwritten() {
        ProblemDetail problem = factory.create(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "Service Unavailable", "Try later", request("/api/intentos", null),
                EngineErrorCode.SERVICE_UNAVAILABLE, Map.of("retryAfterSeconds", 30));

        assertThat(params(problem)).containsEntry("retryAfterSeconds", 30);
    }

    @Test
    void aCallerRetryDelayIsAdvertisedTheSameInTheHeaderAndTheBody() {
        var response = factory.response(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "Service Unavailable", "Try later", request("/api/intentos", null),
                EngineErrorCode.SERVICE_UNAVAILABLE, Map.of("retryAfterSeconds", 30));

        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("30");
        assertThat(params(response.getBody())).containsEntry("retryAfterSeconds", 30);
    }

    @Test
    void theDefaultRetryDelayIsAdvertisedTheSameInTheHeaderAndTheBody() {
        var response = factory.response(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "Service Unavailable", "Try later", request("/api/intentos", null),
                EngineErrorCode.SERVICE_UNAVAILABLE, Map.of("dependency", "roadmap"));

        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("5");
        assertThat(params(response.getBody())).containsEntry("retryAfterSeconds", 5);
    }

    @Test
    void anEntityAdvertisesTheRetryDelayItsProblemCarries() {
        ProblemDetail problem = factory.create(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "Service Unavailable", "Try later", request("/api/intentos", null),
                EngineErrorCode.SERVICE_UNAVAILABLE, Map.of("retryAfterSeconds", 12));

        var response = factory.entity(problem);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("12");
        assertThat(response.getBody()).isSameAs(problem);
    }

    @Test
    void anEntityPrefersTheUpstreamRetryHintOverTheProblemParams() {
        ProblemDetail problem = factory.create(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "Service Unavailable", "Try later", request("/api/intentos", null),
                EngineErrorCode.SERVICE_UNAVAILABLE, Map.of("retryAfterSeconds", 12));

        var response = factory.entity(problem, "17");

        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("17");
        assertThat(response.getBody()).isSameAs(problem);
    }

    @Test
    void anEntityFallsBackToTheProblemParamsWithoutAnUpstreamRetryHint() {
        ProblemDetail problem = factory.create(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "Service Unavailable", "Try later", request("/api/intentos", null),
                EngineErrorCode.SERVICE_UNAVAILABLE, Map.of("retryAfterSeconds", 12));

        var response = factory.entity(problem, " ");

        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("12");
        assertThat(response.getBody()).isSameAs(problem);
    }

    @Test
    void anUpstreamRateLimitKeepsTheProblemParamsRetryHint() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.TOO_MANY_REQUESTS, "Rate limited");
        problem.setProperty("params", Map.of("retryAfterSeconds", 30));

        var response = factory.entity(problem, null);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("30");
        assertThat(response.getBody()).isSameAs(problem);
    }

    @Test
    void anUpstreamProblemKeepsItsMembersAndGainsTheCallerRequestId() {
        ProblemDetail upstream = ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY, "Upstream detail");
        upstream.setType(URI.create("https://tpi.utn.frc/errors/student-git-not-configured"));
        upstream.setInstance(URI.create("/api/practical-challenge/attempts"));
        upstream.setProperty("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
        upstream.setProperty("timestamp", "2026-10-21T10:48:31Z");

        factory.addRequestId(upstream, request("/api/intentos", "req-motor-7"));

        assertThat(upstream.getInstance().toString()).isEqualTo("/api/practical-challenge/attempts");
        assertThat(upstream.getProperties())
                .containsEntry("code", "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED")
                .containsEntry("timestamp", "2026-10-21T10:48:31Z")
                .containsEntry("request_id", "req-motor-7");
    }

    @Test
    void anEntityOfAnotherStatusAdvertisesNoRetry() {
        ProblemDetail problem = factory.create(HttpStatus.CONFLICT, "conflict", "Conflict", "Rejected",
                request("/api/intentos", null), EngineErrorCode.CONFLICT, Map.of("retryAfterSeconds", 12));

        assertThat(factory.entity(problem).getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
    }

    @Test
    void aWrittenUnavailableProblemAdvertisesTheSameDelayInTheHeaderAndTheBody() throws Exception {
        ObjectMapper mapper = mock(ObjectMapper.class);
        ProblemDetailsFactory writer = new ProblemDetailsFactory(mapper);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(response.getOutputStream()).thenReturn(mock(ServletOutputStream.class));

        writer.write(response, request("/api/intentos", null), HttpStatus.SERVICE_UNAVAILABLE,
                "service-unavailable", "Service Unavailable", "Try later");

        ArgumentCaptor<ProblemDetail> written = ArgumentCaptor.forClass(ProblemDetail.class);
        verify(mapper).writeValue(any(ServletOutputStream.class), written.capture());
        verify(response).setHeader(HttpHeaders.RETRY_AFTER, "5");
        assertThat(params(written.getValue())).containsEntry("retryAfterSeconds", 5);
    }

    @Test
    void onlyAnUnavailableDependencyAdvertisesARetryDelay() {
        ProblemDetail problem = factory.create(HttpStatus.BAD_GATEWAY, "bad-gateway", "Bad Gateway", "Invalid",
                request("/api/intentos", null), EngineErrorCode.BAD_GATEWAY, Map.of("dependency", "accounting"));

        assertThat(params(problem)).doesNotContainKey("retryAfterSeconds");
    }

    @Test
    void errorsAreAnEmptyListOutsideFieldValidation() {
        ProblemDetail problem = factory.create(HttpStatus.NOT_FOUND, "challenge-not-found", "Not Found",
                "Missing", request("/api/challenges/1", null));

        assertThat(problem.getProperties().get("errors")).isEqualTo(List.of());
    }

    @Test
    void theTimestampIsAnUtcInstantWithItsZone() {
        Instant before = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        ProblemDetail problem = factory.create(HttpStatus.CONFLICT, "conflict", "Conflict", "Rejected",
                request("/api/challenges", null));
        Instant after = Instant.now();

        String timestamp = (String) problem.getProperties().get("timestamp");
        assertThat(timestamp).endsWith("Z").matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}Z");
        assertThat(Instant.parse(timestamp)).isBetween(before, after);
    }

    @Test
    void theRequestIdIsKeptAlongTheContractMembers() {
        ProblemDetail problem = factory.create(HttpStatus.CONFLICT, "conflict", "Conflict", "Rejected",
                request("/api/challenges", "req-7"));

        assertThat(problem.getProperties())
                .containsEntry("request_id", "req-7")
                .containsKeys("code", "params", "errors", "timestamp");
    }

    @Test
    void theResponseCarriesTheExplicitCodeAndTheProblemMediaType() {
        var response = factory.response(HttpStatus.NOT_FOUND, "route-not-found", "Route not found",
                "No route", request("/api/unknown", null), EngineErrorCode.ROUTE_NOT_FOUND, Map.of());

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties()).containsEntry("code", "ROUTE_NOT_FOUND");
    }

    @Test
    void aWrittenProblemCarriesTheCodeTheFilterChose() throws Exception {
        ObjectMapper mapper = mock(ObjectMapper.class);
        ProblemDetailsFactory writer = new ProblemDetailsFactory(mapper);
        HttpServletResponse response = mock(HttpServletResponse.class);
        ServletOutputStream output = mock(ServletOutputStream.class);
        when(response.getOutputStream()).thenReturn(output);

        writer.write(response, request("/correccion/1/resultado", null), HttpStatus.UNAUTHORIZED,
                "signature-invalid", "Invalid callback signature", "Bad signature",
                EngineErrorCode.ENGINE_CALLBACK_SIGNATURE_INVALID);

        ArgumentCaptor<ProblemDetail> written = ArgumentCaptor.forClass(ProblemDetail.class);
        verify(mapper).writeValue(eq(output), written.capture());
        assertThat(written.getValue().getProperties()).containsEntry("code", "ENGINE_CALLBACK_SIGNATURE_INVALID");
        verify(response).setStatus(401);
    }

    @Test
    void aWrittenProblemWithoutCodeUsesTheGenericCodeOfItsStatus() throws Exception {
        ObjectMapper mapper = mock(ObjectMapper.class);
        ProblemDetailsFactory writer = new ProblemDetailsFactory(mapper);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(response.getOutputStream()).thenReturn(mock(ServletOutputStream.class));

        writer.write(response, request("/api/challenges", null), HttpStatus.FORBIDDEN,
                "access-denied", "Access denied", "No permission");

        ArgumentCaptor<ProblemDetail> written = ArgumentCaptor.forClass(ProblemDetail.class);
        verify(mapper).writeValue(any(ServletOutputStream.class), written.capture());
        assertThat(written.getValue().getProperties()).containsEntry("code", "FORBIDDEN");
    }

    @Test
    void responseWithoutExplicitCodeUsesStatusDefault() {
        HttpServletRequest request = request("/api/challenges", "req-123");

        ResponseEntity<ProblemDetail> response = factory.response(
                HttpStatus.BAD_REQUEST,
                "bad-request",
                "Bad request",
                "Invalid parameters",
                request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getProperties()).containsEntry("code", "BAD_REQUEST");
        assertThat(response.getBody().getProperties()).containsEntry("request_id", "req-123");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> params(ProblemDetail problem) {
        return (Map<String, Object>) problem.getProperties().get("params");
    }

    private HttpServletRequest request(String uri, String requestId) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn(uri);
        when(request.getHeader(IdentityHeaders.REQUEST_ID)).thenReturn(requestId);
        return request;
    }
}
