package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceSolutionExceptionHandlerTest {

    private final ReferenceSolutionExceptionHandler handler = new ReferenceSolutionExceptionHandler();

    @Test
    void mapsEachClassifiedRejectionToItsCodeAndKeepsTheLegacyType() {
        assertRejection(HttpStatus.CONFLICT, "PRACTICAL_REFERENCE_SOLUTION_CONFLICT");
        assertRejection(HttpStatus.NOT_FOUND, "PRACTICAL_REFERENCE_SOLUTION_CHALLENGE_NOT_FOUND");
        assertRejection(HttpStatus.FORBIDDEN, "PRACTICAL_REFERENCE_SOLUTION_FORBIDDEN");
        assertRejection(HttpStatus.BAD_REQUEST, "PRACTICAL_REFERENCE_SOLUTION_CONTENT_INVALID");
    }

    @Test
    void mapsAMalformedBodyToBadRequest() {
        ResponseEntity<ErrorApi> response = handler.malformed();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("BAD_REQUEST");
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/reference-solution-400");
        assertNoStore(response);
    }

    @Test
    void mapsAPersistenceFailureWithoutExposingIt() {
        ResponseEntity<ErrorApi> response = handler.persistenceUnavailable();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_REFERENCE_STORAGE_UNAVAILABLE");
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/reference-solution-503");
        assertThat(response.getBody().getDetail()).isEqualTo("Private reference storage is temporarily unavailable");
        assertNoStore(response);
    }

    private void assertRejection(HttpStatus status, String code) {
        ResponseEntity<ErrorApi> response = handler.rejected(new ReferenceSolutionException(status, "safe detail"));

        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo(code);
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/reference-solution-" + status.value());
        assertThat(response.getBody().getDetail()).isEqualTo("safe detail");
        assertThat(response.getBody().getTitle()).isEqualTo(status.getReasonPhrase());
        assertNoStore(response);
    }

    private static void assertNoStore(ResponseEntity<ErrorApi> response) {
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    }
}
