package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActivatedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptTechnicallyAbortedException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptProvisioningPendingException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeNotFailedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubTokenScopeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.IncompleteChallengeContentException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.MisplacedTestSourceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProvisioningRetryRateLimitedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentIdentityUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateOperationInFlightException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateOperationNotCompletedException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateOperationPayloadMismatchException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateCommitIncompleteException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.UnsupportedProviderException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.HiddenTestRelocationConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotReadyException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Exception mappings shared by the practical challenge and the Git workspace
 * web layers. Both expose authoring operations that reach the Git provider, so
 * both translate the same workspace failures into the same problem+json
 * responses and a caller never gets a different status for the same failure.
 */
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.AbstractClassWithoutAbstractMethod", "PMD.CommentSize"})
public abstract class WorkspaceExceptionMappings {

    /** Logger of the provider detail the answer hides. */
    private static final Logger LOG = LoggerFactory.getLogger(WorkspaceExceptionMappings.class);

    /** Key of the unavailable dependency in the problem params. */
    private static final String DEPENDENCY = "dependency";

    /** Seconds the client must wait before retrying an activation-pending operation. */
    private static final int RETRY_AFTER_SECONDS = 3;

    /**
     * Translates an invalid path or an unsupported provider into a 400, each
     * with its own {@code type} slug.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler({InvalidWorkspacePathException.class, UnsupportedProviderException.class})
    public ResponseEntity<ErrorApi> badRequest(Exception exception) {
        PracticalErrorCode code = exception instanceof InvalidWorkspacePathException
                ? PracticalErrorCode.PRACTICAL_WORKSPACE_PATH_INVALID : PracticalErrorCode.PRACTICAL_PROVIDER_UNSUPPORTED;
        return build(HttpStatus.BAD_REQUEST, code, exception.getMessage());
    }

    /**
     * Translates a repository outside the authorized organization into a 403,
     * so a platform service knows the token was refused by scope and not by a
     * transient provider failure.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(GitHubTokenScopeException.class)
    public ResponseEntity<ErrorApi> tokenScopeRefused(GitHubTokenScopeException exception) {
        return build(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_GITHUB_TOKEN_SCOPE, exception.getMessage());
    }

    /**
     * Translates an {@link AssessmentAccessDeniedException} into a 403 with the
     * platform's access-denied slug, shared by every advice that reads an
     * attempt. It carries the single public message. The status is what
     * distinguishes the cases: the attempt detail answers 403 for an attempt that
     * is not the student's while an unknown id answers 404, so on that endpoint
     * existence is not hidden.
     * @param exception the exception thrown
     * @return the response with the single public message
     */
    @ExceptionHandler(AssessmentAccessDeniedException.class)
    public ResponseEntity<ErrorApi> attemptReadAccessDenied(AssessmentAccessDeniedException exception) {
        return build(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, exception.getMessage());
    }

    /**
     * Translates a course-scoped read of a course the caller does not teach into
     * a 403, with the platform's access-denied slug.
     * @param exception the exception thrown
     * @return the response with the single public message
     */
    @ExceptionHandler(CourseAccessDeniedException.class)
    public ResponseEntity<ErrorApi> courseAccessDenied(CourseAccessDeniedException exception) {
        return build(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, exception.getMessage());
    }

    /**
     * Translates an unreachable course source into a retryable 503: the teaching
     * assignment could not be confirmed, so the read is not denied and the caller
     * can ask again later.
     * @param exception the exception thrown
     * @return the response with the single public message
     */
    @ExceptionHandler(TeachingMembershipUnavailableException.class)
    public ResponseEntity<ErrorApi> teachingMembershipUnavailable(TeachingMembershipUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "teaching-membership-unavailable", exception.getMessage(), Map.of(DEPENDENCY, "courses"));
    }

    /**
     * Translates a rejected provider credential into a 503 with its own problem
     * title. An expired app token is an infrastructure failure, not a session
     * problem, so it must never answer 401.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(ProviderAuthException.class)
    public ResponseEntity<ErrorApi> providerCredentialRejected(ProviderAuthException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE,
                PracticalErrorCode.PRACTICAL_GIT_CREDENTIAL_REJECTED, "provider-credential-rejected",
                "Git provider credential rejected", exception.getMessage(), Map.of(), List.of());
    }

    /**
     * Translates a template save that wrote the tests branch but not the main
     * branch into a 409: saving again completes it.
     * @param exception the exception thrown
     * @return the response telling the professor to save again
     */
    @ExceptionHandler(TemplateCommitIncompleteException.class)
    public ResponseEntity<ErrorApi> templateCommitIncomplete(TemplateCommitIncompleteException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_TEMPLATE_COMMIT_INCOMPLETE, exception.getMessage());
    }

    /**
     * Translates a test source written outside the tests tree into a 400.
     * @param exception the exception thrown
     * @return the response naming the misplaced files
     */
    @ExceptionHandler(MisplacedTestSourceException.class)
    public ResponseEntity<ErrorApi> misplacedTestSource(MisplacedTestSourceException exception) {
        return build(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED, exception.getMessage());
    }

    /**
     * Translates incomplete authoring content into a 400 that names the missing
     * pieces, so the editor tells the professor what is left to configure.
     * @param exception the exception thrown
     * @return the response with the missing pieces
     */
    @ExceptionHandler(IncompleteChallengeContentException.class)
    public ResponseEntity<ErrorApi> incompleteContent(IncompleteChallengeContentException exception) {
        return build(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_CHALLENGE_CONTENT_INCOMPLETE, exception.getMessage());
    }

    /**
     * Translates a caller that is not the owner of the resource into a 403.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(AttemptOwnerMismatchException.class)
    public ResponseEntity<ErrorApi> forbidden(AttemptOwnerMismatchException exception) {
        return build(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_OWNER, exception.getMessage());
    }

    /**
     * Translates a reference conflict into a 409.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(RepositoryConflictException.class)
    public ResponseEntity<ErrorApi> conflict(RepositoryConflictException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT, exception.getMessage());
    }

    /**
     * Translates a repeated operation id whose save is still running into a retryable 409.
     * @param exception the exception thrown
     * @return the response asking the caller to repeat the same request
     */
    @ExceptionHandler(TemplateOperationInFlightException.class)
    public ResponseEntity<ErrorApi> templateOperationInFlight(TemplateOperationInFlightException exception) {
        ResponseEntity<ErrorApi> problem = build(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT, exception.getMessage());
        return ResponseEntity.status(problem.getStatusCode()).headers(problem.getHeaders())
                .header("Retry-After", String.valueOf(RETRY_AFTER_SECONDS)).body(problem.getBody());
    }

    /**
     * Translates a repeated operation id that finished with another payload into a non retryable 409.
     * @param exception the exception thrown
     * @return the response with the refusal
     */
    @ExceptionHandler(TemplateOperationPayloadMismatchException.class)
    public ResponseEntity<ErrorApi> templateOperationPayloadMismatch(
            TemplateOperationPayloadMismatchException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH,
                exception.getMessage());
    }

    /**
     * Translates a repeated operation id whose first attempt failed after writing part of the save into a non
     * retryable 409: the save was never confirmed, so it is not answered with a success.
     * @param exception the exception thrown
     * @return the response asking the caller to reload and save under a new operation id
     */
    @ExceptionHandler(TemplateOperationNotCompletedException.class)
    public ResponseEntity<ErrorApi> templateOperationNotCompleted(TemplateOperationNotCompletedException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_TEMPLATE_OPERATION_NOT_COMPLETED,
                exception.getMessage());
    }

    /**
     * Translates a challenge template that is not ready (missing, public or not
     * marked as a template) into a 422 with its own {@code type} slug that names
     * what is missing, so the professor fixes the template instead of the
     * student receiving the raw provider error.
     * @param exception the exception thrown
     * @return the response with the missing piece
     */
    @ExceptionHandler(ChallengeTemplateNotReadyException.class)
    public ResponseEntity<ErrorApi> challengeTemplateNotReady(ChallengeTemplateNotReadyException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_TEMPLATE_NOT_READY, exception.getMessage());
    }

    /**
     * Translates an exceeded provider rate limit into a 429 carrying the
     * Retry-After header.
     * @param exception the exception thrown
     * @return the response with the retry hint
     */
    @ExceptionHandler(ProviderRateLimitException.class)
    public ResponseEntity<ErrorApi> rateLimited(ProviderRateLimitException exception) {
        ErrorApi body = ProblemResponses.body(HttpStatus.TOO_MANY_REQUESTS,
                PracticalErrorCode.PRACTICAL_GIT_PROVIDER_RATE_LIMITED, "provider-rate-limited",
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(), exception.getMessage(),
                Map.of("retryAfterSeconds", exception.getRetryAfterSeconds()), List.of());
        body.setRetryAfterSeconds(exception.getRetryAfterSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(body);
    }

    /**
     * Translates a challenge whose template repository is still being created
     * (or could not be created) into a 409 with its own {@code type} slug, so a
     * caller that needs the repository waits instead of seeing a provider 404 or
     * 500. While the repository is being created the answer carries
     * {@code Retry-After}; once the provisioning failed, waiting is pointless and
     * the header is left out.
     * @param exception the exception thrown
     * @return the response telling the caller to wait, or that the repository failed
     */
    @ExceptionHandler(ChallengeProvisioningException.class)
    public ResponseEntity<ErrorApi> challengeProvisioning(ChallengeProvisioningException exception) {
        return challengeProvisioningResponse(exception);
    }

    /**
     * Builds the response of a challenge whose template repository is still
     * being created (or could not be created). It is static so every advice
     * that has to expose the refusal, even one that cannot extend this class,
     * answers the exact same problem details.
     * @param exception the exception thrown
     * @return the response telling the caller to wait, or that the repository failed
     */
    public static ResponseEntity<ErrorApi> challengeProvisioningResponse(ChallengeProvisioningException exception) {
        ErrorApi body = ProblemResponses.body(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_CHALLENGE_PROVISIONING, "challenge-provisioning",
                HttpStatus.CONFLICT.getReasonPhrase(), exception.getMessage(),
                Map.of("provisioningStatus", exception.getStatus().name()), List.of());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.CONFLICT)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (exception.getRetryAfterSeconds() > 0) {
            body.setRetryAfterSeconds((long) exception.getRetryAfterSeconds());
            response.header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()));
        }
        return response.body(body);
    }

    /**
     * Translates a retry requested for a challenge whose provisioning did not
     * fail into a 409 with its own {@code type} slug.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(ChallengeNotFailedException.class)
    public ResponseEntity<ErrorApi> challengeNotFailed(ChallengeNotFailedException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FAILED, exception.getMessage());
    }

    /**
     * Translates too frequent manual provisioning retries into a 429 carrying
     * the {@code Retry-After} header.
     * @param exception the exception thrown
     * @return the response with the retry hint
     */
    @ExceptionHandler(ProvisioningRetryRateLimitedException.class)
    public ResponseEntity<ErrorApi> provisioningRetryRateLimited(ProvisioningRetryRateLimitedException exception) {
        ErrorApi body = ProblemResponses.body(HttpStatus.TOO_MANY_REQUESTS, PracticalErrorCode.RATE_LIMITED,
                "provisioning-retry-rate-limited", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                exception.getMessage(), Map.of("retryAfterSeconds", exception.getRetryAfterSeconds()), List.of());
        body.setRetryAfterSeconds((long) exception.getRetryAfterSeconds());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(body);
    }

    /**
     * Translates an operation that needs a student workspace still being
     * prepared into a 409 with its own {@code type} slug. It never carries a
     * {@code Retry-After}: the caller polls the provisioning state instead.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(WorkspaceNotReadyException.class)
    public ResponseEntity<ErrorApi> workspaceNotReady(WorkspaceNotReadyException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_READY, exception.getMessage());
    }

    /**
     * Translates an operation that reached a READY attempt whose activation is
     * still pending into a 409 with the retry hint. The workspace is ready but the
     * academic start and the data plane are not open yet.
     * @param exception the exception thrown
     * @return the response with the retry hint
     */
    @ExceptionHandler(AttemptNotActivatedException.class)
    public ResponseEntity<ErrorApi> attemptNotActivated(AttemptNotActivatedException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .header(HttpHeaders.RETRY_AFTER, "3")
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(ProblemResponses.body(HttpStatus.CONFLICT,
                        PracticalErrorCode.PRACTICAL_ACTIVATION_PENDING,
                        PracticalErrorCode.PRACTICAL_ACTIVATION_PENDING.legacySlug(), "Activation pending",
                        exception.getMessage(), Map.of("retry_after_seconds", RETRY_AFTER_SECONDS), List.of()));
    }

    /**
     * Translates an operation that reached a technically aborted attempt into a
     * 409 with the recognizable technical reason. It is terminal: the caller must
     * navigate back to the web instead of retrying the dead identity.
     * @param exception the exception thrown
     * @return the response with the technical reason
     */
    @ExceptionHandler(AttemptTechnicallyAbortedException.class)
    public ResponseEntity<ErrorApi> attemptTechnicallyAborted(AttemptTechnicallyAbortedException exception) {
        return ProblemResponses.coded(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_ATTEMPT_TECHNICALLY_ABORTED,
                PracticalErrorCode.PRACTICAL_ATTEMPT_TECHNICALLY_ABORTED.legacySlug(), exception.getMessage(),
                Map.of("technical_abort_reason", exception.getReason() == null ? "" : exception.getReason(),
                        "technical_aborted_at", exception.getAbortedAt() == null ? "" : exception.getAbortedAt(),
                        "cleanup_state", exception.getCleanupState() == null ? "" : exception.getCleanupState()));
    }

    /**
     * Translates a start that waited for the student workspace and found it
     * still being prepared into a retryable 503 carrying {@code Retry-After}. The
     * attempt exists and keeps being prepared, so asking again with the same id
     * resumes it.
     * @param exception the exception thrown
     * @return the response with the retry hint
     */
    @ExceptionHandler(AttemptProvisioningPendingException.class)
    public ResponseEntity<ErrorApi> attemptProvisioningPending(AttemptProvisioningPendingException exception) {
        ErrorApi body = ProblemResponses.body(HttpStatus.SERVICE_UNAVAILABLE,
                PracticalErrorCode.PRACTICAL_WORKSPACE_PROVISIONING, "workspace-provisioning",
                HttpStatus.SERVICE_UNAVAILABLE.getReasonPhrase(), exception.getMessage(), Map.of(), List.of());
        body.setRetryAfterSeconds((long) exception.getRetryAfterSeconds());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(body);
    }

    /**
     * Translates a missing workspace configuration into a 503.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(WorkspaceNotConfiguredException.class)
    public ResponseEntity<ErrorApi> notConfigured(WorkspaceNotConfiguredException exception) {
        return build(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED, exception.getMessage());
    }

    /**
     * Translates a hidden test that cannot move under the backend component into a 422.
     * @param exception the exception thrown
     * @return the response naming the path
     */
    @ExceptionHandler(HiddenTestRelocationConflictException.class)
    public ResponseEntity<ErrorApi> hiddenTestRelocationConflict(HiddenTestRelocationConflictException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_HIDDEN_TEST_RELOCATION_CONFLICT,
                exception.getMessage());
    }

    /**
     * Translates a student without the Git account the course provider requires
     * into a 422. It is a business prerequisite, so the answer does not depend on
     * the provider being available and carries the normalized provider.
     * @param exception the exception thrown
     * @return the response naming the required provider
     */
    @ExceptionHandler(StudentGitNotConfiguredException.class)
    public ResponseEntity<ErrorApi> studentGitNotConfigured(StudentGitNotConfiguredException exception) {
        return ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY,
                PracticalErrorCode.PRACTICAL_STUDENT_GIT_NOT_CONFIGURED, "student-git-not-configured",
                "The student has no Git account configured for the course provider",
                Map.of("provider", exception.providerSlug()));
    }

    /**
     * Translates an unavailable or malformed Users identity response into a
     * retryable 503. It is a dependency failure, never the student's missing
     * account, so the internal cause is not exposed.
     * @return the response naming the identity dependency
     */
    @ExceptionHandler(StudentIdentityUnavailableException.class)
    public ResponseEntity<ErrorApi> studentIdentityUnavailable() {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "identity-unavailable", "The student identity could not be resolved",
                Map.of(DEPENDENCY, "identity"));
    }

    /**
     * Translates a permanent provider rejection (a 4xx other than 401, 403, 409
     * and 429, such as a 422 or a resource that does not exist) into a 502 with
     * its own {@code type} slug. The provider answered, so it is not an outage
     * and retrying the same request will not help; the answer carries a fixed
     * message because the provider detail (paths, statuses) is logged instead
     * of returned.
     * @param exception the exception thrown
     * @return the response naming the Git provider as the rejecting dependency
     */
    @ExceptionHandler(ProviderClientException.class)
    public ResponseEntity<ErrorApi> providerRejected(ProviderClientException exception) {
        LOG.warn("The Git provider rejected a request: {}", exception.getMessage());
        return ProblemResponses.coded(HttpStatus.BAD_GATEWAY, PracticalErrorCode.BAD_GATEWAY, "provider-rejected",
                "The Git provider rejected the request", Map.of(DEPENDENCY, "git-provider"));
    }

    /**
     * Translates a transient provider failure into a 503.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(ProviderTransientException.class)
    public ResponseEntity<ErrorApi> transientProvider(ProviderTransientException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "provider-unavailable", exception.getMessage(), Map.of(DEPENDENCY, "git-provider"));
    }

    /**
     * Translates a {@code @Valid} validation error into a 400, concatenating
     * the field and the message of each error found.
     * @param exception the validation exception thrown by Spring
     * @return the response with the detail of the invalid fields
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorApi> validationError(MethodArgumentNotValidException exception) {
        String fieldErrors = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> error.getField() + ": " + error.getDefaultMessage())
                .distinct()
                .collect(Collectors.joining("; "));
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                "validation-error", HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The submitted data is not valid. " + fieldErrors, Map.of(),
                ValidationErrors.fields(exception.getBindingResult().getFieldErrors()));
    }

    /**
     * Builds a coded problem+json response using the legacy slug of the code.
     * @param status the HTTP status of the response
     * @param code the stable error code, which must hold a legacy slug
     * @param message the detail message of the problem
     * @return the response with the problem detail
     */
    protected ResponseEntity<ErrorApi> build(HttpStatus status, PracticalErrorCode code, String message) {
        return ProblemResponses.coded(status, code, message);
    }

    /**
     * Builds an uncoded problem+json response, kept for advices not yet migrated
     * to the common error contract.
     * @param status the HTTP status of the response
     * @param typeSlug the slug appended to the shared type prefix
     * @param message the detail message of the problem
     * @return the response with the problem detail
     */
    protected ResponseEntity<ErrorApi> build(HttpStatus status, String typeSlug, String message) {
        return ProblemResponses.problem(status, typeSlug, message);
    }
}
