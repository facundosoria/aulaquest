package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.exceptions.WorkspaceExceptionMappings;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateSnapshotNotFoundException;

import lombok.NoArgsConstructor;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/**
 * Exception handler of the template snapshot endpoint. It inherits the shared
 * workspace mappings (authentication, rate limit, transient failures, missing
 * configuration) and adds the two failures specific to reading a base template.
 */
@RestControllerAdvice(assignableTypes = TemplateSnapshotController.class)
@NoArgsConstructor
public class TemplateSnapshotExceptionHandler extends WorkspaceExceptionMappings {

    /**
     * Translates an unknown frontend selection into the common coded problem body.
     * @param exception the frontend validation rejection
     * @return the coded 400 response
     */
    @ExceptionHandler(FrontendKindException.class)
    public ResponseEntity<ErrorApi> invalidFrontendKind(FrontendKindException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, exception.code(), exception.getMessage());
    }

    /**
     * Translates an unknown challenge type, or one with no base template, into a 404.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(TemplateSnapshotNotFoundException.class)
    public ResponseEntity<ErrorApi> notFound(TemplateSnapshotNotFoundException exception) {
        return ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND,
                "template-snapshot-not-found", exception.getMessage());
    }

    /**
     * Specializes the inherited provider-rejection mapping for the snapshot
     * endpoint: the base template could not be read, so the answer names the
     * template instead of the generic provider rejection. The provider message
     * is not echoed.
     * @param exception the exception thrown
     * @return the response with a fixed detail
     */
    @Override
    @ExceptionHandler(ProviderClientException.class)
    public ResponseEntity<ErrorApi> providerRejected(ProviderClientException exception) {
        return baseTemplateUnavailable(exception);
    }

    /**
     * Translates a base template the provider refuses or cannot find into a 502,
     * never the generic 500. The provider message is not echoed.
     * @param exception the exception thrown
     * @return the response with a fixed detail
     */
    public ResponseEntity<ErrorApi> baseTemplateUnavailable(ProviderClientException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_GATEWAY, PracticalErrorCode.BAD_GATEWAY,
                "template-base-unavailable", "The base template repository could not be read",
                Map.of("dependency", "git-provider"));
    }
}
