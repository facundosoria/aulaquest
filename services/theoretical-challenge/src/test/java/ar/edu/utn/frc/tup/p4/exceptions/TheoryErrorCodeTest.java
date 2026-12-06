package ar.edu.utn.frc.tup.p4.exceptions;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU107-CA1 - issue #93: el codigo generico que corresponde a cada status cuando el rechazo no trae uno propio.
 */
class TheoryErrorCodeTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "UNAUTHORIZED, UNAUTHENTICATED",
        "FORBIDDEN, FORBIDDEN",
        "NOT_FOUND, NOT_FOUND",
        "METHOD_NOT_ALLOWED, METHOD_NOT_ALLOWED",
        "NOT_ACCEPTABLE, NOT_ACCEPTABLE",
        "CONFLICT, CONFLICT",
        "UNSUPPORTED_MEDIA_TYPE, UNSUPPORTED_MEDIA_TYPE",
        "SERVICE_UNAVAILABLE, SERVICE_UNAVAILABLE",
        "BAD_GATEWAY, INTERNAL_ERROR",
        "INTERNAL_SERVER_ERROR, INTERNAL_ERROR",
        "BAD_REQUEST, BAD_REQUEST",
        "UNPROCESSABLE_ENTITY, BAD_REQUEST",
        "TOO_MANY_REQUESTS, BAD_REQUEST"
    })
    @DisplayName("HU107-CA1 · issue #93 · genericFor devuelve el codigo compartido del status")
    void genericForMapsEveryStatus(final HttpStatus status, final TheoryErrorCode expected) {
        assertThat(TheoryErrorCode.genericFor(status)).isEqualTo(expected);
    }

    @Test
    @DisplayName("HU107-CA1 · issue #93 · un codigo de negocio sale con el status que declara")
    void businessCodeCarriesItsStatus() {
        assertThat(TheoryErrorCode.THEORY_ITEM_TYPE_DEFERRED.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(TheoryErrorCode.THEORY_ATTEMPT_DEADLINE_PASSED.status()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("Issue #189: el intento inexistente tiene su codigo, distinto del 404 generico, y sale con 404")
    void missingAttemptHasItsOwnNotFoundCode() {
        final AttemptNotFoundException missing = new AttemptNotFoundException();

        assertThat(missing.code()).isEqualTo(TheoryErrorCode.THEORY_ATTEMPT_NOT_FOUND).isNotEqualTo(TheoryErrorCode.NOT_FOUND);
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missing.getReason()).isEqualTo("no existe el intento");
    }
}
