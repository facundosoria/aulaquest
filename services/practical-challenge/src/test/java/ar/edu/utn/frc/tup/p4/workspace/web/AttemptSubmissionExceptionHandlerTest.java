package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

/** Code and params emitted by the submission-read advice. */
class AttemptSubmissionExceptionHandlerTest {

    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    private final AttemptSubmissionExceptionHandler handler = new AttemptSubmissionExceptionHandler();

    @Test
    void codesAnAbsentAttempt() {
        var response = handler.attemptNotFound(new AttemptNotFoundException("a1"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_ATTEMPT_NOT_FOUND");
        assertThat(response.getBody().getType()).isEqualTo(TYPE_PREFIX + "attempt-not-found");
    }

    @Test
    void codesADeniedAccessAsForbidden() {
        ErrorApi body = handler.attemptReadAccessDenied(new AssessmentAccessDeniedException()).getBody();

        assertThat(body.getCode()).isEqualTo("FORBIDDEN");
        assertThat(body.getType()).isEqualTo(TYPE_PREFIX + "access-denied");
    }

    @Test
    void codesAnOversizedSubmission() {
        var response = handler.tooLarge(new SubmissionReviewTooLargeException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_SUBMISSION_TOO_LARGE");
        assertThat(response.getBody().getType()).isEqualTo(TYPE_PREFIX + "submission-too-large");
    }

    @Test
    void marksTheGitProviderOfARejectedRead() {
        var response = handler.providerRejected(new ProviderClientException("x"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody().getCode()).isEqualTo("BAD_GATEWAY");
        assertThat(response.getBody().getType()).isEqualTo(TYPE_PREFIX + "provider-rejected");
        assertThat(response.getBody().getParams()).containsEntry("dependency", "git-provider");
        assertThat(new ProviderClientException("x").getMessage()).isNotNull();
    }
}
