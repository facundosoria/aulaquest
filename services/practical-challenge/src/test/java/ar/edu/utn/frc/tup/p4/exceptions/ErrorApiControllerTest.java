package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import jakarta.servlet.RequestDispatcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

/** The {@code /error} controller answers the common body from the container error attributes. */
class ErrorApiControllerTest {

    private final ErrorApiController controller = new ErrorApiController();

    private static MockHttpServletRequest dispatch(Object status, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");
        request.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, status);
        request.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, uri);
        request.setAttribute(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("jdbc:secret"));
        return request;
    }

    @ParameterizedTest
    @CsvSource({
            "400, BAD_REQUEST", "401, UNAUTHENTICATED", "403, FORBIDDEN", "404, ROUTE_NOT_FOUND",
            "405, METHOD_NOT_ALLOWED", "406, NOT_ACCEPTABLE", "413, PAYLOAD_TOO_LARGE",
            "415, UNSUPPORTED_MEDIA_TYPE", "429, RATE_LIMITED", "500, INTERNAL_ERROR", "502, BAD_GATEWAY",
            "503, SERVICE_UNAVAILABLE", "504, TIMEOUT", "409, BAD_REQUEST", "507, INTERNAL_ERROR"
    })
    void picksTheGenericCodeOfTheStatus(int status, String code) {
        ResponseEntity<ErrorApi> response = controller.error(dispatch(status, "/some/path"));

        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getCode()).isEqualTo(code);
        assertThat(response.getBody().getStatus()).isEqualTo(status);
        assertThat(response.getBody().getInstance()).isEqualTo("/some/path");
        assertThat(response.getBody().getParams()).isEmpty();
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void neverShowsTheCauseOfTheError() {
        ErrorApi body = controller.error(dispatch(500, "/x")).getBody();

        assertThat(body.getMessage()).isEqualTo("An unexpected error occurred.");
        assertThat(body.getType()).isEqualTo("https://tpi.utn.frc/errors/unexpected-error");
        assertThat(body.toString()).doesNotContain("secret");
    }

    @Test
    void fallsBackToInternalErrorWithoutStatusAttribute() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/error");

        ResponseEntity<ErrorApi> response = controller.error(request);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody().getCode()).isEqualTo("INTERNAL_ERROR");
    }

    @Test
    void ignoresAStatusThatIsNotAnHttpStatus() {
        assertThat(controller.error(dispatch(999, "/x")).getStatusCode().value()).isEqualTo(500);
        assertThat(controller.error(dispatch("oops", "/x")).getStatusCode().value()).isEqualTo(500);
    }
}
