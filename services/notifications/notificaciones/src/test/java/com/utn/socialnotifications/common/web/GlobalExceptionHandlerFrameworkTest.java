package com.utn.socialnotifications.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Framework failures reach the client in the contract shape, each with its own code. */
class GlobalExceptionHandlerFrameworkTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();
    private final MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/notifications/x");

    @Test
    void anUnsupportedContentTypeIs415() throws Exception {
        assertThat(code(new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN,
                List.of(MediaType.APPLICATION_JSON)))).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void anUnsatisfiableAcceptIs406() throws Exception {
        assertThat(code(new HttpMediaTypeNotAcceptableException(List.of(MediaType.APPLICATION_JSON))))
                .isEqualTo("NOT_ACCEPTABLE");
    }

    @Test
    void aTooLargeUploadIs413() throws Exception {
        assertThat(code(new MaxUploadSizeExceededException(10L))).isEqualTo("PAYLOAD_TOO_LARGE");
    }

    @Test
    void aTimedOutRequestIsATimeout() throws Exception {
        assertThat(code(new AsyncRequestTimeoutException())).isEqualTo("TIMEOUT");
    }

    @Test
    void otherFrameworkStatusesMapToTheirGenericCode() throws Exception {
        assertThat(code(new ErrorResponseException(HttpStatus.CONFLICT))).isEqualTo("CONFLICT");
        assertThat(code(new ErrorResponseException(HttpStatus.FORBIDDEN))).isEqualTo("FORBIDDEN");
        assertThat(code(new ErrorResponseException(HttpStatus.UNAUTHORIZED))).isEqualTo("UNAUTHENTICATED");
        assertThat(code(new ErrorResponseException(HttpStatus.NOT_FOUND))).isEqualTo("NOT_FOUND");
        assertThat(code(new ErrorResponseException(HttpStatus.I_AM_A_TEAPOT))).isEqualTo("BAD_REQUEST");
        assertThat(code(new ErrorResponseException(HttpStatus.BAD_GATEWAY))).isEqualTo("INTERNAL_ERROR");
    }

    @Test
    void anErrorAfterTheResponseWasSentAddsNothing() {
        final MockHttpServletResponse committed = new MockHttpServletResponse();
        committed.setCommitted(true);

        assertThat(handler.unexpected(new IllegalStateException("late"), request, committed)).isNull();
    }

    @Test
    void anUnexpectedErrorWithoutAResponseIsStill500() {
        final ResponseEntity<ProblemDetail> response = handler.unexpected(new IllegalStateException("x"), request,
                null);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
    }

    @SuppressWarnings("unchecked")
    private String code(final Exception exception) throws Exception {
        final ResponseEntity<Object> response = handler.handleException(exception,
                new ServletWebRequest(request, new MockHttpServletResponse()));
        final ProblemDetail problem = (ProblemDetail) response.getBody();
        return String.valueOf(((Map<String, Object>) problem.getProperties()).get("code"));
    }
}
