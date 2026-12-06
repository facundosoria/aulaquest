package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.RequestDispatcher;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.ObjectMapper;

/**
 * Every error dispatch answers RFC 9457 problem+json with the labels of its own
 * status, and falls back to a sanitized 500 when the container does not say which
 * status failed.
 */
class ApiErrorProblemLabelsTest {

    private static final String RUTA = "/api/engine-challenge/dispatch-fallido";

    private final ProblemDetailsFactory problems = new ProblemDetailsFactory(new ObjectMapper());
    private final ApiErrorController controller = new ApiErrorController(problems);

    @ParameterizedTest
    @CsvSource({
        "401, not-authenticated, Not authenticated,"
                + " A valid identity is required for this request.",
        "403, access-denied, Access denied,"
                + " You do not have permission for this operation.",
        "404, route-not-found, Route not found,"
                + " The requested route does not exist.",
        "405, method-not-allowed, Method not allowed,"
                + " The requested HTTP method is not supported.",
        "415, unsupported-media-type, Unsupported media type,"
                + " The request media type is not supported.",
        "400, invalid-request, Invalid request,"
                + " The request is invalid.",
        "503, unexpected-error, Unexpected error,"
                + " An unexpected error occurred.",
        "418, unexpected-error, Unexpected error,"
                + " An unexpected error occurred."
    })
    void labelsComeFromTheDispatchedStatus(
            int status, String type, String title, String detail) {
        ResponseEntity<ProblemDetail> response = dispatch(status);

        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        ProblemDetail problem = response.getBody();
        assertThat(problem.getStatus()).isEqualTo(status);
        assertThat(problem.getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/" + type);
        assertThat(problem.getTitle()).isEqualTo(title);
        assertThat(problem.getDetail()).isEqualTo(detail);
        assertThat(problem.getInstance()).hasToString(RUTA);
    }

    @Test
    void aStatusTheContainerCannotNameBecomesAInternalServerError() {
        ResponseEntity<ProblemDetail> response = dispatch(999);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getStatus())
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(response.getBody().getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/unexpected-error");
    }

    @Test
    void aMissingStatusCodeBecomesAInternalServerError() {
        ResponseEntity<ProblemDetail> response =
                controller.error(new MockHttpServletRequest("GET", RUTA));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getType().toString())
                .isEqualTo("https://tpi.utn.frc/errors/unexpected-error");
    }

    @Test
    void aNonNumericStatusCodeBecomesAInternalServerError() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", RUTA);
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, "not-a-code");

        ResponseEntity<ProblemDetail> response = controller.error(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody().getStatus())
                .isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
    }

    @Test
    void instanceNamesTheFailedRouteWhenTheContainerReportsIt() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", RUTA);
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 404);
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/ruta/que/fallo");

        ResponseEntity<ProblemDetail> response = controller.error(request);

        assertThat(response.getBody().getInstance()).hasToString("/ruta/que/fallo");
    }

    @Test
    void instanceKeepsTheRequestUriWhenTheFailedRouteIsNotAPath() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", RUTA);
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 404);
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, 42);

        ResponseEntity<ProblemDetail> response = controller.error(request);

        assertThat(response.getBody().getInstance()).hasToString(RUTA);
    }

    @Test
    void aMethodNotAllowedDispatchNamesTheReceivedVerb() {
        MockHttpServletRequest request = new MockHttpServletRequest("PATCH", RUTA);
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 405);

        ProblemDetail problem = controller.error(request).getBody();

        assertThat(problem.getProperties()).containsEntry("code", "METHOD_NOT_ALLOWED");
        assertThat(problem.getProperties().get("params")).isEqualTo(Map.of("method", "PATCH"));
    }

    @Test
    void anotherDispatchNamesNoVerb() {
        ProblemDetail problem = dispatch(415).getBody();

        assertThat(problem.getProperties()).containsEntry("code", "UNSUPPORTED_MEDIA_TYPE");
        assertThat(problem.getProperties().get("params")).isEqualTo(Map.of());
    }

    @Test
    void anUnavailableDispatchAdvertisesTheSameDelayInTheHeaderAndTheBody() {
        ResponseEntity<ProblemDetail> response = dispatch(503);

        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("5");
        assertThat(response.getBody().getProperties().get("params"))
                .isEqualTo(Map.of("retryAfterSeconds", 5));
    }

    @Test
    void anUnknownRouteDispatchAnswersTheRouteCode() {
        ProblemDetail problem = dispatch(404).getBody();

        assertThat(problem.getProperties()).containsEntry("code", "ROUTE_NOT_FOUND");
    }

    private ResponseEntity<ProblemDetail> dispatch(int statusCode) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", RUTA);
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, statusCode);
        return controller.error(request);
    }
}
