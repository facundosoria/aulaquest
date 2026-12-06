package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitAccessUpgradeForbiddenException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitAuthorizationNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialGroupNameConflictException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialGroupNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCredentialInactiveException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitSerializationUnavailableException;

import lombok.NoArgsConstructor;

import org.springframework.core.annotation.Order;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

/**
 * Problem+json answers of the teacher Git profile API. Every answer is
 * {@code no-store}; a foreign id and an absent id share the same body, and no
 * handler ever includes a bearer, a hash or another owner's identifier.
 */
@RestControllerAdvice(assignableTypes = {TeacherGitProfileController.class,
        TeacherGitCredentialGroupController.class, TeacherGitActivityController.class})
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitProfileExceptionHandler {

    /** Slug of the conflict problems of the profile API. */
    private static final String CONFLICT_SLUG = "conflict";

    /** Slug of the validation problems of the profile API. */
    private static final String VALIDATION_SLUG = "validation-error";

    /** Title of the validation problems. */
    private static final String VALIDATION_TITLE = "Validation error";

    /**
     * Translates a profile validation failure into a 400 with the snake_case field path.
     * @param exception the exception thrown
     * @return the bad-request problem
     */
    @ExceptionHandler(TeacherGitProfileValidationException.class)
    public ResponseEntity<ErrorApi> validation(TeacherGitProfileValidationException exception) {
        List<ErrorFieldApi> errors = exception.getField() == null ? List.of()
                : List.of(ErrorFieldApi.builder().field(exception.getField())
                        .code(PracticalErrorCode.VALIDATION_INVALID_VALUE.code()).params(Map.of()).build());
        return noStore(ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                VALIDATION_SLUG, VALIDATION_TITLE, exception.getMessage(), Map.of(), errors));
    }

    /**
     * Translates an absent or foreign credential into the generic 404.
     * @param exception the exception thrown
     * @return the not-found problem
     */
    @ExceptionHandler(TeacherGitAuthorizationNotFoundException.class)
    public ResponseEntity<ErrorApi> credentialNotFound(TeacherGitAuthorizationNotFoundException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND, "not-found",
                HttpStatus.NOT_FOUND.getReasonPhrase(), exception.getMessage(), Map.of(), List.of()));
    }

    /**
     * Translates an absent or foreign group into the generic 404.
     * @param exception the exception thrown
     * @return the not-found problem
     */
    @ExceptionHandler(TeacherGitCredentialGroupNotFoundException.class)
    public ResponseEntity<ErrorApi> groupNotFound(TeacherGitCredentialGroupNotFoundException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND, "not-found",
                HttpStatus.NOT_FOUND.getReasonPhrase(), exception.getMessage(), Map.of(), List.of()));
    }

    /**
     * Translates a duplicate live group name into a 409.
     * @param exception the exception thrown
     * @return the conflict problem
     */
    @ExceptionHandler(TeacherGitCredentialGroupNameConflictException.class)
    public ResponseEntity<ErrorApi> groupNameConflict(TeacherGitCredentialGroupNameConflictException exception) {
        return conflict(PracticalErrorCode.GIT_CREDENTIAL_GROUP_NAME_CONFLICT, "Conflict", exception.getMessage());
    }

    /**
     * Translates an access increase attempt into a 409.
     * @param exception the exception thrown
     * @return the conflict problem
     */
    @ExceptionHandler(TeacherGitAccessUpgradeForbiddenException.class)
    public ResponseEntity<ErrorApi> accessUpgrade(TeacherGitAccessUpgradeForbiddenException exception) {
        return conflict(PracticalErrorCode.GIT_CREDENTIAL_ACCESS_UPGRADE_FORBIDDEN, "Conflict",
                exception.getMessage());
    }

    /**
     * Translates a reduction of an inactive credential into a 409.
     * @param exception the exception thrown
     * @return the conflict problem
     */
    @ExceptionHandler(TeacherGitCredentialInactiveException.class)
    public ResponseEntity<ErrorApi> inactive(TeacherGitCredentialInactiveException exception) {
        return conflict(PracticalErrorCode.GIT_CREDENTIAL_INACTIVE, "Conflict", exception.getMessage());
    }

    /**
     * Translates exhausted serialization retries into a safe 503.
     * @param exception the exception thrown
     * @return the unavailable problem
     */
    @ExceptionHandler(TeacherGitSerializationUnavailableException.class)
    public ResponseEntity<ErrorApi> serializationUnavailable(TeacherGitSerializationUnavailableException exception) {
        return noStore(ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "service-unavailable", HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(), exception.getMessage(),
                Map.of(), List.of()));
    }

    private static ResponseEntity<ErrorApi> conflict(PracticalErrorCode code, String title, String detail) {
        return noStore(ProblemResponses.coded(HttpStatus.CONFLICT, code, CONFLICT_SLUG, title, detail,
                Map.of(), List.of()));
    }

    private static ResponseEntity<ErrorApi> noStore(ResponseEntity<ErrorApi> response) {
        return ResponseEntity.status(response.getStatusCode())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .cacheControl(CacheControl.noStore())
                .body(response.getBody());
    }
}
