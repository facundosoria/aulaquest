package ar.edu.utn.frc.tup.p4.common.exceptions;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.controllers.GlobalExceptionHandler;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Unit tests of the shared BackofficeException hierarchy (RFC 9457 common error contract).
 */
@Tag("unit")
@DisplayName("Unit tests for the shared BackofficeException hierarchy")
class BackofficeExceptionTest {

    /** Handler under test for the ProblemDetail translation; it has no dependencies. */
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    @DisplayName("ResourceNotFoundException carries 404 and its message")
    void resourceNotFoundException_withMessage_hasNotFoundStatusAndReason() {
        // GIVEN
        String message = "Parameter PAR-99 was not found";

        // WHEN
        ResourceNotFoundException exception = new ResourceNotFoundException(message);

        // THEN
        assertEquals(HttpStatus.NOT_FOUND.value(), exception.getStatusCode().value());
        assertEquals(message, exception.getReason());
        assertEquals(BackofficeErrorCode.NOT_FOUND, exception.getErrorCode());
    }

    @Test
    @DisplayName("ResourceNotFoundException with explicit code and params carries both")
    void resourceNotFoundException_withCodeAndParams_hasCustomCodeAndParams() {
        // GIVEN
        Map<String, Object> params = Map.of("key", "PAR-99");

        // WHEN
        ResourceNotFoundException exception = new ResourceNotFoundException(
                BackofficeErrorCode.BACKOFFICE_PARAMETER_NOT_FOUND, params, "Parameter PAR-99 not found");

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_PARAMETER_NOT_FOUND, exception.getErrorCode());
        assertEquals(params, exception.getParams());
    }

    @Test
    @DisplayName("BusinessConflictException carries 409")
    void businessConflictException_withMessage_hasConflictStatus() {
        // GIVEN / WHEN
        BusinessConflictException exception = new BusinessConflictException("Model is not APPROVED");

        // THEN
        assertEquals(HttpStatus.CONFLICT.value(), exception.getStatusCode().value());
        assertEquals(BackofficeErrorCode.CONFLICT, exception.getErrorCode());
    }

    @Test
    @DisplayName("BusinessConflictException with code and params carries both")
    void businessConflictException_withCodeAndParams_hasCustomCodeAndParams() {
        // GIVEN
        Map<String, Object> params = Map.of("indicator", "TEST", "courseId", "1");

        // WHEN
        BusinessConflictException exception = new BusinessConflictException(
                BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_DUPLICATE, params, "Duplicate threshold");

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_DUPLICATE, exception.getErrorCode());
        assertEquals(params, exception.getParams());
    }

    @Test
    @DisplayName("BusinessRuleViolationException carries 422")
    void businessRuleViolationException_withMessage_hasUnprocessableStatus() {
        // GIVEN / WHEN
        BusinessRuleViolationException exception =
                new BusinessRuleViolationException("No reference cases loaded");

        // THEN
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY.value(), exception.getStatusCode().value());
        assertEquals(BackofficeErrorCode.VALIDATION_ERROR, exception.getErrorCode());
    }

    @Test
    @DisplayName("ExternalServiceUnavailableException carries 503 and keeps the cause")
    void externalServiceUnavailableException_withCause_hasServiceUnavailableStatusAndCause() {
        // GIVEN
        IllegalStateException cause = new IllegalStateException("T01 timeout");

        // WHEN
        ExternalServiceUnavailableException exception =
                new ExternalServiceUnavailableException("Identity service is unavailable", cause);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE.value(), exception.getStatusCode().value());
        assertSame(cause, exception.getCause());
        assertEquals(BackofficeErrorCode.SERVICE_UNAVAILABLE, exception.getErrorCode());
    }

    @Test
    @DisplayName("InvalidParameterValueException with cause carries 400 and preserves the cause")
    void invalidParameterValueException_withCause_hasBadRequestStatusAndCause() {
        // GIVEN
        IllegalArgumentException cause = new IllegalArgumentException("Illegal base64 character");

        // WHEN
        InvalidParameterValueException exception =
                new InvalidParameterValueException("Invalid logo payload", cause);

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST.value(), exception.getStatusCode().value());
        assertSame(cause, exception.getCause());
        assertEquals(BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_INVALID_FORMAT, exception.getErrorCode());
    }

    @Test
    @DisplayName("InvalidParameterValueException with code and params carries both")
    void invalidParameterValueException_withCodeAndParams_hasCustomCodeAndParams() {
        // GIVEN
        Map<String, Object> params = Map.of("key", "PAR-01");

        // WHEN
        InvalidParameterValueException exception = new InvalidParameterValueException(
                BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE, params, "Value out of range");

        // THEN
        assertEquals(HttpStatus.BAD_REQUEST.value(), exception.getStatusCode().value());
        assertEquals(BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE, exception.getErrorCode());
        assertEquals(params, exception.getParams());
    }

    @Test
    @DisplayName("The global handler maps a 404 business exception to ProblemDetail with compatibility")
    void handleResponseStatusException_withResourceNotFound_returnsProblemDetailWith404() {
        // GIVEN
        ResourceNotFoundException exception = new ResourceNotFoundException("Provider not found");

        // WHEN
        ResponseEntity<ProblemDetail> response = handler.handleResponseStatusException(exception);

        // THEN
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND.value(), body.getStatus());
        assertEquals(HttpStatus.NOT_FOUND.getReasonPhrase(), body.getProperties().get("error"));
        assertEquals("Provider not found", body.getProperties().get("message"));
        assertEquals("Provider not found", body.getDetail());
        assertEquals("NOT_FOUND", body.getProperties().get("code"));
        assertNotNull(body.getProperties().get("timestamp"));
    }

    @Test
    @DisplayName("The global handler maps a 409 business exception to ProblemDetail with compatibility")
    void handleResponseStatusException_withBusinessConflict_returnsProblemDetailWith409() {
        // GIVEN
        BusinessConflictException exception = new BusinessConflictException("Duplicated provider");

        // WHEN
        ResponseEntity<ProblemDetail> response = handler.handleResponseStatusException(exception);

        // THEN
        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("Duplicated provider", response.getBody().getProperties().get("message"));
        assertEquals("CONFLICT", response.getBody().getProperties().get("code"));
    }

    @Test
    @DisplayName("The global handler maps a 422 business exception to ProblemDetail with compatibility")
    void handleResponseStatusException_withBusinessRuleViolation_returnsProblemDetailWith422() {
        // GIVEN
        BusinessRuleViolationException exception =
                new BusinessRuleViolationException("Results do not cover every active case");

        // WHEN
        ResponseEntity<ProblemDetail> response = handler.handleResponseStatusException(exception);

        // THEN
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, response.getStatusCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT.value(), response.getBody().getStatus());
        assertEquals("VALIDATION_ERROR", response.getBody().getProperties().get("code"));
    }

    @Test
    @DisplayName("The global handler maps a 503 business exception to ProblemDetail with compatibility")
    void handleResponseStatusException_withExternalServiceUnavailable_returnsProblemDetailWith503() {
        // GIVEN
        ExternalServiceUnavailableException exception = new ExternalServiceUnavailableException(
                "Identity service is unavailable", new IllegalStateException("timeout"));

        // WHEN
        ResponseEntity<ProblemDetail> response = handler.handleResponseStatusException(exception);

        // THEN
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertEquals("Identity service is unavailable", response.getBody().getProperties().get("message"));
        assertEquals("SERVICE_UNAVAILABLE", response.getBody().getProperties().get("code"));
    }
}
