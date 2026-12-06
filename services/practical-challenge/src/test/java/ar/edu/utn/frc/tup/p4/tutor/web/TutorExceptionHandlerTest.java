package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDisabledException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorInteractionNotAllowedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorMaterialsUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorSessionNotInitializedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorReferenceInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorResultUncertainException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorReferenceInvalidException.Reason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class TutorExceptionHandlerTest {

    private final TutorExceptionHandler handler = new TutorExceptionHandler();

    @Test
    void mapsUncertainResultToConflictWithSafeSameKeyInstructions() {
        var response = handler.uncertainResult(new TutorResultUncertainException(new RuntimeException("private")));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/tutor-result-uncertain");
        assertThat(response.getBody().getMessage()).contains("same client request id").doesNotContain("private");
    }

    @Test
    void mapsAnUnknownAttemptToNotFound() {
        ResponseEntity<ErrorApi> response = handler.attemptNotFound(new AttemptNotFoundException("attempt-1"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).contains("attempt-1");
    }

    @Test
    void mapsADisabledTutorToForbiddenWithTheStableCode() {
        ResponseEntity<ErrorApi> response = handler.tutorDisabled(new TutorDisabledException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        ErrorApi body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getCode()).isEqualTo("TUTOR_DISABLED");
        assertThat(body.getType()).isNull();
        assertThat(body.getDetail()).isNull();
        assertThat(body.getMessage()).isEqualTo("The AI tutor is not enabled for this attempt");
    }

    @Test
    void mapsAClosedAttemptToConflict() {
        ResponseEntity<ErrorApi> response = handler.interactionConflict(
                new TutorInteractionNotAllowedException("closed"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("closed");
    }

    @Test
    void mapsAMissingSessionToConflict() {
        ResponseEntity<ErrorApi> response = handler.interactionConflict(
                new TutorSessionNotInitializedException("attempt-1"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void mapsAReachedUsageLimitToTooManyRequests() {
        ResponseEntity<ErrorApi> response = handler.usageLimitReached(
                new TutorUsageLimitReachedException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("The AI tutor usage limit has been reached");
    }

    @Test
    void mapsAnInvalidProviderResponseToBadGatewayWithoutLeakingDetails() {
        ResponseEntity<ErrorApi> response = handler.tutorUnavailable(
                new TutorProviderContractException("sensitive provider details"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getMessage()).isEqualTo("The AI tutor is temporarily unavailable");
    }

    @Test
    void mapsAServerFailureWithoutPublishingTheInternalReason() {
        ResponseEntity<ErrorApi> response = handler.tutorServerError(
                new TutorReferenceInvalidException(Reason.MISSING_REVISION));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/tutor-server-error");
        assertThat(response.getBody().getError()).isEqualTo("Internal Server Error");
        assertThat(response.getBody().getMessage()).isEqualTo(
                "The tutor could not respond due to a server error. Please try again later.");
        assertThat(response.getBody().getDetail()).isEqualTo(response.getBody().getMessage());
    }

    @Test
    void mapsAnUnavailableProviderToBadGateway() {
        ResponseEntity<ErrorApi> response = handler.tutorUnavailable(
                new TutorServiceUnavailableException("timeout"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }

    @Test
    void givesEveryTutorErrorACodeAndKeepsTheUntypedOnesUntyped() {
        ErrorApi notFound = handler.attemptNotFound(new AttemptNotFoundException("a")).getBody();
        ErrorApi closed = handler.interactionConflict(new TutorInteractionNotAllowedException("closed")).getBody();
        ErrorApi noSession = handler.interactionConflict(new TutorSessionNotInitializedException("a")).getBody();
        ErrorApi gateway = handler.tutorUnavailable(new TutorServiceUnavailableException("t")).getBody();
        ErrorApi unreadable = handler.unreadableRequest(null).getBody();

        assertThat(notFound.getCode()).isEqualTo("PRACTICAL_ATTEMPT_NOT_FOUND");
        assertThat(closed.getCode()).isEqualTo("PRACTICAL_TUTOR_INTERACTION_NOT_ALLOWED");
        assertThat(noSession.getCode()).isEqualTo("PRACTICAL_TUTOR_SESSION_NOT_INITIALIZED");
        assertThat(gateway.getCode()).isEqualTo("BAD_GATEWAY");
        assertThat(gateway.getParams()).containsEntry("dependency", "tutor");
        assertThat(unreadable.getCode()).isEqualTo("BAD_REQUEST");
        assertThat(java.util.List.of(notFound, closed, noSession, gateway, unreadable))
                .allSatisfy(body -> assertThat(body.getType()).isNull());
    }

    @Test
    void addsTheRetryHintOnlyWhenTheProviderSentASecondsValue() {
        ErrorApi numeric = handler.usageLimitReached(
                new TutorUsageLimitReachedException("30", new RuntimeException())).getBody();
        ErrorApi httpDate = handler.usageLimitReached(new TutorUsageLimitReachedException(
                "Wed, 21 Oct 2026 07:28:00 GMT", new RuntimeException())).getBody();

        assertThat(numeric.getCode()).isEqualTo("PRACTICAL_TUTOR_USAGE_LIMIT_REACHED");
        assertThat(numeric.getParams()).containsEntry("retryAfterSeconds", 30L);
        assertThat(httpDate.getParams()).isEmpty();
    }

    @Test
    void codesTheTypedTutorErrors() {
        ErrorApi uncertain = handler.uncertainResult(new TutorResultUncertainException(new RuntimeException()))
                .getBody();
        ErrorApi server = handler.tutorServerError(new TutorReferenceInvalidException(Reason.MISSING_REVISION))
                .getBody();

        assertThat(uncertain.getCode()).isEqualTo("PRACTICAL_TUTOR_RESULT_UNCERTAIN");
        assertThat(server.getCode()).isEqualTo("PRACTICAL_TUTOR_SERVER_ERROR");
    }

    @Test
    void hidesTheMessageOfAnInvalidArgument() {
        ErrorApi body = handler.invalidArgument(new IllegalArgumentException("internal cursor secret")).getBody();

        assertThat(body.getCode()).isEqualTo("BAD_REQUEST");
        assertThat(body.getMessage()).isEqualTo("The request is not valid").doesNotContain("secret");
        assertThat(body.getType()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"NOT_FOUND,404", "FORBIDDEN,403", "UNAVAILABLE,503"})
    void mapsAMaterialListingFailureToItsControlledStatusWithoutProviderDetail(
            TutorMaterialsUnavailableException.Reason reason, int status) {
        ResponseEntity<ErrorApi> response = handler.materialsUnavailable(new TutorMaterialsUnavailableException(
                reason, "The tutor material could not be listed", new RuntimeException("private")));

        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getMessage()).doesNotContain("private");
    }

    @Test
    void mapsAnUnusableMaterialSelectionToAControlledUnprocessableEntity() {
        ResponseEntity<ErrorApi> response = handler.documentSelectionInvalid(
                new ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDocumentSelectionInvalidException("private"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/tutor-document-selection-invalid");
        assertThat(response.getBody().getMessage()).doesNotContain("private");
    }
}
