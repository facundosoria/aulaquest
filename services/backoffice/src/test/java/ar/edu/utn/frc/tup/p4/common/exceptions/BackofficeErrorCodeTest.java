package ar.edu.utn.frc.tup.p4.common.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for BackofficeErrorCode enum.
 */
@Tag("unit")
@DisplayName("Unit tests for BackofficeErrorCode")
class BackofficeErrorCodeTest {

    @ParameterizedTest
    @CsvSource({
            "BAD_REQUEST, BAD_REQUEST",
            "UNAUTHORIZED, UNAUTHENTICATED",
            "FORBIDDEN, FORBIDDEN",
            "NOT_FOUND, NOT_FOUND",
            "METHOD_NOT_ALLOWED, METHOD_NOT_ALLOWED",
            "NOT_ACCEPTABLE, NOT_ACCEPTABLE",
            "CONFLICT, CONFLICT",
            "PAYLOAD_TOO_LARGE, PAYLOAD_TOO_LARGE",
            "UNSUPPORTED_MEDIA_TYPE, UNSUPPORTED_MEDIA_TYPE",
            "TOO_MANY_REQUESTS, RATE_LIMITED",
            "BAD_GATEWAY, BAD_GATEWAY",
            "SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE",
            "GATEWAY_TIMEOUT, TIMEOUT",
            "INTERNAL_SERVER_ERROR, INTERNAL_ERROR"
    })
    @DisplayName("fromHttpStatus resolves expected generic code")
    void fromHttpStatus_standardStatuses_resolvesExpectedCode(HttpStatus status, BackofficeErrorCode expected) {
        // GIVEN / WHEN
        BackofficeErrorCode resolved = BackofficeErrorCode.fromHttpStatus(status);

        // THEN
        assertEquals(expected, resolved);
    }

    @Test
    @DisplayName("fromHttpStatus resolves null status to INTERNAL_ERROR")
    void fromHttpStatus_nullStatus_returnsInternalError() {
        // GIVEN / WHEN
        BackofficeErrorCode resolved = BackofficeErrorCode.fromHttpStatus(null);

        // THEN
        assertEquals(BackofficeErrorCode.INTERNAL_ERROR, resolved);
    }

    @Test
    @DisplayName("fromHttpStatus resolves 422 to VALIDATION_ERROR")
    void fromHttpStatus_unprocessableContent_returnsValidationError() {
        // GIVEN / WHEN
        BackofficeErrorCode resolved = BackofficeErrorCode.fromHttpStatus(HttpStatus.UNPROCESSABLE_CONTENT);

        // THEN
        assertEquals(BackofficeErrorCode.VALIDATION_ERROR, resolved);
    }

    @Test
    @DisplayName("all codes have non-null httpStatus and title, and are error statuses")
    void allCodes_haveNonNullHttpStatusAndTitle() {
        // GIVEN / WHEN / THEN
        for (BackofficeErrorCode code : BackofficeErrorCode.values()) {
            assertNotNull(code.getHttpStatus(), "HttpStatus should not be null for " + code);
            assertNotNull(code.getTitle(), "Title should not be null for " + code);
            assertTrue(
                    code.getHttpStatus().is4xxClientError() || code.getHttpStatus().is5xxServerError(),
                    "HttpStatus should be 4xx or 5xx error for " + code + " but was " + code.getHttpStatus()
            );
        }
    }

    @Test
    @DisplayName("BACKOFFICE_EXPORT_FAILED resolves to 500 INTERNAL_SERVER_ERROR")
    void exportFailed_hasInternalServerErrorStatus() {
        // GIVEN / WHEN
        HttpStatus status = BackofficeErrorCode.BACKOFFICE_EXPORT_FAILED.getHttpStatus();

        // THEN
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, status);
    }
}
