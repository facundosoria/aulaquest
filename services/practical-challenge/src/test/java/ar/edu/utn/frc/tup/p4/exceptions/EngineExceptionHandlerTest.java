package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class EngineExceptionHandlerTest {

    private final EngineExceptionHandler handler = new EngineExceptionHandler();

    @Test
    void mapsAnUnreadableBodyToBadRequest() {
        ResponseEntity<ErrorApi> response = handler.unreadableRequest();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/malformed-request-body");
        assertThat(response.getBody().getDetail()).isEqualTo("The body contains an invalid value");
        assertThat(response.getBody().getCode()).isEqualTo("BAD_REQUEST");
        assertThat(response.getBody().getParams()).isEmpty();
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void mapsAnInvalidEvaluationRequestToBadRequest() {
        ResponseEntity<ErrorApi> response =
                handler.invalidRequest(new InvalidEvaluationRequestException("Unsafe file path"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/invalid-evaluation-request");
        assertThat(response.getBody().getMessage()).isEqualTo("Unsafe file path");
        assertThat(response.getBody().getDetail()).isEqualTo("Unsafe file path");
    }

    @Test
    void emitsTheLimitsThatTheEvaluationRequestBroke() {
        ResponseEntity<ErrorApi> response = handler.invalidRequest(new InvalidEvaluationRequestException(
                "The solution has more than 50 files", Map.of("maxFiles", 50)));

        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_EVALUATION_REQUEST_INVALID");
        assertThat(response.getBody().getParams()).containsEntry("maxFiles", 50);
        assertThat(new InvalidEvaluationRequestException("x", new RuntimeException()).getParams()).isEmpty();
    }

    @Test
    void mapsAnEngineInputNotFoundToNotFound() {
        ResponseEntity<ErrorApi> response =
                handler.notFound(new EngineInputNotFoundException("Challenge tests", "demo-sum"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/engine-input-not-found");
    }

    @Test
    void mapsAnUnavailableBugFixBaselineToConflict() {
        ResponseEntity<ErrorApi> response = handler.bugFixBaseline(new BugFixBaselineException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_BUG_FIX_BASELINE_NOT_READY, "Baseline is pending"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_BUG_FIX_BASELINE_NOT_READY");
    }

    @Test
    void mapsAnAttemptNotFoundToNotFound() {
        ResponseEntity<ErrorApi> response = handler.attemptNotFound(new AttemptNotFoundException("s-1"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/attempt-not-found");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_ATTEMPT_NOT_FOUND");
    }

    @Test
    void mapsAnAccessDeniedToForbidden() {
        ResponseEntity<ErrorApi> response = handler.accessDenied(new AssessmentAccessDeniedException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/access-denied");
        assertThat(response.getBody().getDetail()).isEqualTo("The attempt is not available to the caller");
        assertThat(response.getBody().getCode()).isEqualTo("FORBIDDEN");
    }

    @Test
    void mapsAnUnavailableCourseSourceToServiceUnavailable() {
        ResponseEntity<ErrorApi> response = handler.teachingMembershipUnavailable(
                new TeachingMembershipUnavailableException(new RuntimeException("source down")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/teaching-membership-unavailable");
        assertThat(response.getBody().getDetail()).isEqualTo("The course teaching membership could not be confirmed");
        assertThat(response.getBody().getCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.getBody().getParams()).containsEntry("dependency", "courses");
    }

    @Test
    void mapsAValidationFailureWithFieldErrorsAndWithoutTheRejectedValue() throws Exception {
        ResponseEntity<ErrorApi> response = handler.validationError(ValidationFixtures.invalidBody());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/validation-error");
        assertThat(response.getBody().getCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(response.getBody().getDetail()).startsWith("The submitted data is not valid. ");
        assertThat(response.getBody().getErrors()).extracting(ErrorFieldApi::getField, ErrorFieldApi::getCode)
                .containsExactlyInAnyOrder(
                        tuple("name", "VALIDATION_REQUIRED"),
                        tuple("code", "VALIDATION_TOO_SHORT"),
                        tuple("quantity", "VALIDATION_OUT_OF_RANGE"),
                        tuple("email", "VALIDATION_INVALID_FORMAT"));
        assertThat(response.getBody().getErrors().toString()).doesNotContain("not-an-email");
    }
}
