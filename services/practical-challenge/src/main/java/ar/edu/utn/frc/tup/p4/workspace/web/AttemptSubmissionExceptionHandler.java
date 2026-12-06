package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.SubmissionReviewTooLargeException;
import lombok.NoArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** Single owner of submission-read errors with safe, distinct permanent outcomes. */
@RestControllerAdvice(assignableTypes = AttemptSubmissionController.class)
@NoArgsConstructor
public class AttemptSubmissionExceptionHandler extends WorkspaceExceptionMappings {
    /**
     * Maps absent or foreign attempts without revealing ownership.
     * @param exception the absent authorized resource
     * @return a safe not-found response
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    public ResponseEntity<ErrorApi> attemptNotFound(AttemptNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND, exception.getMessage());
    }

    /**
     * Maps a permanent review size limit without suggesting a provider retry.
     * @param exception the exceeded budget
     * @return a payload-too-large response
     */
    @ExceptionHandler(SubmissionReviewTooLargeException.class)
    public ResponseEntity<ErrorApi> tooLarge(SubmissionReviewTooLargeException exception) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, PracticalErrorCode.PRACTICAL_SUBMISSION_TOO_LARGE, exception.getMessage());
    }

    /**
     * Keeps permanent provider rejections distinct without leaking their detail.
     * It overrides the shared mapping so the frozen submission read keeps its
     * own message.
     * @param exception the provider rejection, whose detail is not returned
     * @return a safe upstream rejection
     */
    @Override
    @ExceptionHandler(ProviderClientException.class)
    public ResponseEntity<ErrorApi> providerRejected(ProviderClientException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_GATEWAY, PracticalErrorCode.BAD_GATEWAY, "provider-rejected",
                "The provider rejected the frozen submission read", Map.of("dependency", "git-provider"));
    }
}
