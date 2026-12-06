package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.composition.application.GradingSuiteMappingException;
import ar.edu.utn.frc.tup.p4.controllers.AttemptQueryController;
import ar.edu.utn.frc.tup.p4.controllers.LocalAttemptCreationController;
import ar.edu.utn.frc.tup.p4.controllers.PracticalChallengeController;
import ar.edu.utn.frc.tup.p4.controllers.SubmitController;
import ar.edu.utn.frc.tup.p4.authoring.application.ChangeSetValidator.InvalidChangeSetException;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.BaseRevisionUnavailableException;
import ar.edu.utn.frc.tup.p4.authoring.application.WorkspaceSnapshotService.InvalidSnapshotException;
import ar.edu.utn.frc.tup.p4.authoring.domain.exception.AuthoringException;
import ar.edu.utn.frc.tup.p4.authoring.web.AuthoringCopilotController;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;

import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineException;
import ar.edu.utn.frc.tup.p4.bugfix.web.BugFixBaselineController;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineException;
import ar.edu.utn.frc.tup.p4.refactoring.web.RefactoringBaselineController;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptConflictException;
import ar.edu.utn.frc.tup.p4.inline.application.InvalidInlineAnswerException;
import ar.edu.utn.frc.tup.p4.inline.web.InlineAttemptController;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidCommitMessageException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidRepositoryNameException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorIdentityUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.web.ChallengeProvisioningController;
import ar.edu.utn.frc.tup.p4.workspace.web.ProfessorGitEligibilityController;
import ar.edu.utn.frc.tup.p4.workspace.web.StudentGitEligibilityController;
import ar.edu.utn.frc.tup.p4.workspace.web.TemplateAuthoringController;

import lombok.NoArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import tools.jackson.databind.exc.InvalidFormatException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Exception handler for the practical challenge and attempt domain.
 * It translates the domain exceptions and Spring validation/persistence
 * exceptions into the common {@link ErrorApi} {@code application/problem+json}
 * format (RFC 9457). It also inherits the workspace mappings, because
 * creating and editing a challenge reaches the Git provider through the
 * authoring use cases.
 *
 * <p>Also advises {@link TemplateAuthoringController}: its content-status
 * endpoints (the Motor-facing {@code content-exists} backup and the
 * professor-facing {@code content/status}) can throw
 * {@link PracticalChallengeNotFoundException} for a challenge id that does
 * not exist, and the workspace advice otherwise scoped to that controller
 * only carries the Git workspace mappings, not this domain's. Without this,
 * that exception fell through unmapped to a 500.
 */
@RestControllerAdvice(assignableTypes = {
        PracticalChallengeController.class,
        ar.edu.utn.frc.tup.p4.controllers.PracticalTechnologyCatalogController.class,
        ar.edu.utn.frc.tup.p4.controllers.EvaluationRubricController.class,
        ar.edu.utn.frc.tup.p4.criteria.web.CriteriaCatalogController.class,
        ar.edu.utn.frc.tup.p4.criteria.web.CriteriaRubricController.class,
        ar.edu.utn.frc.tup.p4.controllers.LlmGradingRubricController.class,
        ar.edu.utn.frc.tup.p4.controllers.GradingPlanController.class,
        ar.edu.utn.frc.tup.p4.controllers.GradingPlanTemplateController.class,
        AttemptQueryController.class,
        LocalAttemptCreationController.class,
        SubmitController.class,
        TemplateAuthoringController.class,
        AuthoringCopilotController.class,
        ChallengeProvisioningController.class,
        ProfessorGitEligibilityController.class,
        StudentGitEligibilityController.class,
        InlineAttemptController.class,
        ar.edu.utn.frc.tup.p4.sql.web.SqlAssessmentController.class,
        BugFixBaselineController.class,
        RefactoringBaselineController.class,
        ar.edu.utn.frc.tup.p4.sql.web.SqlAttemptController.class,
        ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewChallengeController.class,
        ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewContentStudentController.class,
        ar.edu.utn.frc.tup.p4.vpcr.controllers.ReviewSubmissionController.class
})
@NoArgsConstructor
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.CompareObjectsWithEquals"})
public class PracticalChallengeExceptionHandler extends WorkspaceExceptionMappings {

    /** Logger of the unexpected failures whose cause is not exposed. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PracticalChallengeExceptionHandler.class);

    /** Fixed detail of the 500 answer. */
    private static final String GENERIC_INTERNAL_DETAIL = "An unexpected error occurred";

    /**
     * Reports a plan-owning challenge whose Motor grading mode cannot honour the plan. It is a
     * definitive refusal with its own type, not a duplicate resource.
     * @param exception safe conflict
     * @return existing problem envelope
     */
    @ExceptionHandler(GradingPlanModeUnsupportedException.class)
    ResponseEntity<ErrorApi> gradingPlanModeUnsupported(GradingPlanModeUnsupportedException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_GRADING_PLAN_MODE_UNSUPPORTED,
                exception.getMessage());
    }

    /**
     * Reports a stale candidate without silently replacing another edit.
     * @param exception safe conflict
     * @return existing problem envelope
     */
    @ExceptionHandler(GradingPlanConflictException.class)
    ResponseEntity<ErrorApi> gradingPlanConflict(GradingPlanConflictException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.CONFLICT, exception.getMessage());
    }

    /**
     * Reports a library profile that a challenge still selects.
     * @param exception safe conflict
     * @return existing problem envelope
     */
    @ExceptionHandler(EvaluationProfileInUseException.class)
    ResponseEntity<ErrorApi> evaluationProfileInUse(EvaluationProfileInUseException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.CONFLICT, exception.getMessage());
    }

    /**
     * Reports a library profile that is not the caller's, or does not exist.
     * @param exception safe not-found
     * @return existing problem envelope
     */
    @ExceptionHandler(EvaluationProfileNotFoundException.class)
    ResponseEntity<ErrorApi> evaluationProfileNotFound(EvaluationProfileNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND, exception.getMessage());
    }

    /**
     * Reports a grading plan template that is not the caller's, or does not exist.
     * @param exception safe not-found
     * @return existing problem envelope
     */
    @ExceptionHandler(GradingPlanTemplateNotFoundException.class)
    ResponseEntity<ErrorApi> gradingPlanTemplateNotFound(GradingPlanTemplateNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.NOT_FOUND, exception.getMessage());
    }

    /**
     * Reports simulation cases that do not match the plan, one error per invalid path.
     * @param exception the field-level rejection
     * @return the standard validation problem with {@code errors[]}
     */
    @ExceptionHandler(GradingPlanSimulationInvalidException.class)
    ResponseEntity<ErrorApi> gradingPlanSimulationInvalid(GradingPlanSimulationInvalidException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                PracticalErrorCode.VALIDATION_ERROR.legacySlug(), HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The submitted data is not valid", Map.of(), exception.invalidFields());
    }

    /**
     * Returns the execution started by a save without claiming content was saved.
     * @param exception pending save
     * @return resumable validation
     */
    @ExceptionHandler(ar.edu.utn.frc.tup.p4.bugfix.application.BugFixSavePendingException.class)
    ResponseEntity<ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSavePendingResponse> saveValidationPending(
            ar.edu.utn.frc.tup.p4.bugfix.application.BugFixSavePendingException exception) {
        return ResponseEntity.accepted().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(new ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSavePendingResponse(
                        exception.getOperationId(), exception.getValidationId()));
    }

    /**
     * Translates a failure of the authoring copilot into its stable problem.
     * @param exception the failure
     * @return the Problem Details response
     */
    @ExceptionHandler(AuthoringException.class)
    ResponseEntity<ErrorApi> authoring(AuthoringException exception) {
        return build(exception.getStatus(), exception.getCode(), exception.getMessage());
    }

    /**
     * Rejects an invalid change set with its stable wire code.
     * @param exception the rejection
     * @return the 422 Problem Details response
     */
    @ExceptionHandler(InvalidChangeSetException.class)
    ResponseEntity<ErrorApi> invalidChangeSet(InvalidChangeSetException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_AUTHORING_CHANGE_SET_INVALID,
                exception.getMessage());
    }

    /**
     * Rejects a challenge without a pinned authoring revision.
     * @param exception the rejection
     * @return the 422 Problem Details response
     */
    @ExceptionHandler(BaseRevisionUnavailableException.class)
    ResponseEntity<ErrorApi> baseRevisionUnavailable(BaseRevisionUnavailableException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_AUTHORING_BASE_REVISION_UNAVAILABLE,
                exception.getMessage());
    }

    /**
     * Rejects a snapshot that cannot be built with its stable wire code.
     * @param exception the rejection
     * @return the 422 Problem Details response
     */
    @ExceptionHandler(InvalidSnapshotException.class)
    ResponseEntity<ErrorApi> invalidSnapshot(InvalidSnapshotException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_AUTHORING_CHANGE_SET_INVALID,
                exception.getMessage());
    }

    /**
     * Translates a challenge type without a working flow into a 422.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(UnsupportedChallengeTypeException.class)
    ResponseEntity<ErrorApi> unsupportedChallengeType(UnsupportedChallengeTypeException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_CHALLENGE_TYPE_UNSUPPORTED,
                exception.getMessage());
    }

    /**
     * Translates a variant of a challenge that cannot have one (a variant, or a Sokoban challenge) into a 422.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(ChallengeVariantNotAllowedException.class)
    ResponseEntity<ErrorApi> challengeVariantNotAllowed(ChallengeVariantNotAllowedException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_CHALLENGE_VARIANT_NOT_ALLOWED,
                exception.getMessage());
    }

    /**
     * Translates an invalid frontend kind into a coded 400 response.
     * @param exception the frontend validation rejection
     * @return the response with the stable frontend code
     */
    @ExceptionHandler(FrontendKindException.class)
    ResponseEntity<ErrorApi> frontendKind(FrontendKindException exception) {
        HttpStatus status = exception.code() == PracticalErrorCode.FRONTEND_KIND_UNAVAILABLE
                ? HttpStatus.UNPROCESSABLE_ENTITY : HttpStatus.BAD_REQUEST;
        return build(status, exception.code(), exception.getMessage());
    }

    /**
     * Translates an invalid or conflicting execution composition into its stable code.
     * @param exception the composition rejection
     * @return 409 for a conflict with a published challenge, 422 for a combination that cannot run, else 400
     */
    @ExceptionHandler(CompositionException.class)
    ResponseEntity<ErrorApi> composition(CompositionException exception) {
        HttpStatus status = switch (exception.code()) {
            case COMPOSITION_CONFLICT -> HttpStatus.CONFLICT;
            case EXECUTION_FUNCTION_REQUIRED, EXECUTION_FUNCTION_NOT_APPLICABLE, PERSISTENCE_KIND_NOT_APPLICABLE,
                    PERSISTENCE_KIND_UNAVAILABLE, TECHNOLOGY_SELECTION_UNRESOLVED,
                    TECHNOLOGY_SELECTION_INCONSISTENT, STACK_UNAVAILABLE -> HttpStatus.UNPROCESSABLE_ENTITY;
            default -> HttpStatus.BAD_REQUEST;
        };
        return build(status, exception.code(), exception.getMessage());
    }

    /**
     * Translates a grading file whose suites cannot belong to one evaluated component each.
     * @param exception the refusal, naming the suite and the folders
     * @return 422 with the code of the refusal
     */
    @ExceptionHandler(GradingSuiteMappingException.class)
    ResponseEntity<ErrorApi> gradingSuiteMapping(GradingSuiteMappingException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, exception.code(), exception.getMessage());
    }

    /**
     * Translates a conflict of an inline attempt into a 409 with its own type.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(InlineAttemptConflictException.class)
    ResponseEntity<ErrorApi> inlineConflict(InlineAttemptConflictException exception) {
        return build(HttpStatus.CONFLICT, exception.getCode(), exception.getMessage());
    }

    /**
     * Translates a refusal about the run against the original code of a
     * bug-fixing challenge, with the status and code it carries.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(BugFixBaselineException.class)
    ResponseEntity<ErrorApi> bugFixBaseline(BugFixBaselineException exception) {
        return ProblemResponses.coded(exception.getStatus(), exception.getCode(), exception.getCode().legacySlug(),
                exception.getMessage(), exception.getParams());
    }

    /**
     * Translates a refactoring baseline or preview refusal into its coded response.
     * @param exception the refusal
     * @return the Problem Details response
     */
    @ExceptionHandler(RefactoringBaselineException.class)
    ResponseEntity<ErrorApi> refactoringBaseline(RefactoringBaselineException exception) {
        return build(exception.getStatus(), exception.getCode(), exception.getMessage());
    }

    /**
     * Translates an answer that does not fit its inline challenge into a 400.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(InvalidInlineAnswerException.class)
    ResponseEntity<ErrorApi> invalidInlineAnswer(InvalidInlineAnswerException exception) {
        return build(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_INLINE_ANSWER_INVALID, exception.getMessage());
    }

    /**
     * Rejects a rubric document with a 422 that lists every problem with the path of its field.
     * @param exception the rejection
     * @return the Problem Details response, with one entry in errors per problem
     */
    @ExceptionHandler(InvalidRubricDocumentException.class)
    ResponseEntity<ErrorApi> invalidRubricDocument(InvalidRubricDocumentException exception) {
        List<ErrorFieldApi> fields = exception.errors().stream().map(issue -> ErrorFieldApi.builder()
                .field(issue.path()).code(issue.code().wire()).params(new LinkedHashMap<>(issue.params())).build())
                .toList();
        return ProblemResponses.coded(HttpStatus.UNPROCESSABLE_ENTITY,
                PracticalErrorCode.PRACTICAL_EVALUATION_RUBRIC_DOCUMENT_INVALID,
                PracticalErrorCode.PRACTICAL_EVALUATION_RUBRIC_DOCUMENT_INVALID.legacySlug(),
                HttpStatus.UNPROCESSABLE_ENTITY.getReasonPhrase(),
                "The rubric has " + fields.size() + " problem(s); see errors for the path of each one", Map.of(),
                fields);
    }

    /**
     * Rejects missing or stale prompt approval without exposing private prompt data.
     * @param exception the approval rejection
     * @return the Problem Details response for the rejection
     */
    @ExceptionHandler(GradingPromptApprovalException.class)
    ResponseEntity<ErrorApi> promptApproval(GradingPromptApprovalException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED, exception.getMessage());
    }

    /**
     * Rejects invalid rubric authoring with the existing Problem Details envelope.
     * @param exception the rubric rejection
     * @return the Problem Details response for the rejection
     */
    @ExceptionHandler(InvalidEvaluationRubricException.class)
    ResponseEntity<ErrorApi> invalidRubric(InvalidEvaluationRubricException exception) {
        return build(HttpStatus.BAD_REQUEST, exception.code(), exception.getMessage());
    }

    /**
     * Translates an unreadable request body (invalid JSON) into a 400
     * response, or into the stable language error when the body names a language
     * no enum value carries.
     * @param exception the unreadable body
     * @return the response indicating that the body is invalid
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorApi> unreadableRequest(HttpMessageNotReadableException exception) {
        return unknownFrontendKind(exception).orElseGet(() ->
                LanguageErrors.fromUnreadable(exception).orElseGet(this::unreadableRequest));
    }

    private Optional<ResponseEntity<ErrorApi>> unknownFrontendKind(HttpMessageNotReadableException exception) {
        for (Throwable cause = exception.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof InvalidFormatException invalid
                    && FrontendKind.class.equals(invalid.getTargetType())) {
                return Optional.of(build(HttpStatus.BAD_REQUEST, PracticalErrorCode.FRONTEND_KIND_UNKNOWN,
                        "The frontend_kind must be NONE, ANGULAR, TYPESCRIPT or JAVASCRIPT"));
            }
        }
        return Optional.empty();
    }

    /**
     * Answers any other unreadable body with the generic 400.
     * @return the response indicating that the body is invalid
     */
    ResponseEntity<ErrorApi> unreadableRequest() {
        return build(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST, "The body contains an invalid value");
    }

    /**
     * Translates an attempt request that cannot yield a cohort into a 400.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(InvalidAttemptCohortException.class)
    ResponseEntity<ErrorApi> invalidAttemptCohort(InvalidAttemptCohortException exception) {
        return build(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_ATTEMPT_COHORT_INVALID, exception.getMessage());
    }

    /**
     * Translates {@link PracticalChallengeNotFoundException} into a 404
     * response.
     * @param exception the exception thrown
     * @return the response with the challenge not found message
     */
    @ExceptionHandler(PracticalChallengeNotFoundException.class)
    ResponseEntity<ErrorApi> notFound(PracticalChallengeNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_CHALLENGE_NOT_FOUND, exception.getMessage());
    }

    /**
     * Translates a caller who may see a practical challenge but not edit it into a 403 response.
     * @param exception the exception thrown
     * @return the response with the edit refusal
     */
    @ExceptionHandler(PracticalChallengeEditForbiddenException.class)
    ResponseEntity<ErrorApi> editForbidden(PracticalChallengeEditForbiddenException exception) {
        return build(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_CHALLENGE_EDIT_FORBIDDEN,
                exception.getMessage());
    }

    /**
     * Translates a missing or unreachable Motor authoring context into a 503
     * response.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(MotorAuthoringContextUnavailableException.class)
    ResponseEntity<ErrorApi> motorContextUnavailable(MotorAuthoringContextUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "motor-context-unavailable", exception.getMessage(), Map.of("dependency", "engine"));
    }

    /**
     * Translates a Motor authoring context that must not be imported
     * (another professor's challenge, or not a practical one) into a 403
     * response.
     * @param exception the exception thrown
     * @return the response with the detail
     */
    @ExceptionHandler(MotorAuthoringContextRejectedException.class)
    ResponseEntity<ErrorApi> motorContextRejected(MotorAuthoringContextRejectedException exception) {
        return build(HttpStatus.FORBIDDEN, PracticalErrorCode.PRACTICAL_AUTHORING_CONTEXT_REJECTED, exception.getMessage());
    }

    /**
     * Translates {@link AttemptNotFoundException} into a 404 response.
     * @param exception the exception thrown
     * @return the response with the attempt not found message
     */
    @ExceptionHandler(AttemptNotFoundException.class)
    ResponseEntity<ErrorApi> notFound(AttemptNotFoundException exception) {
        return build(HttpStatus.NOT_FOUND, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_FOUND, exception.getMessage());
    }

    /**
     * Translates a challenge that changed between preparing and persisting an attempt binding into
     * a 422 that names the fields, so the caller retries with the current challenge instead of
     * receiving a generic conflict.
     * @param exception the conflict
     * @return the 422 response
     */
    @ExceptionHandler(AttemptContextChangedException.class)
    ResponseEntity<ErrorApi> attemptContextChanged(AttemptContextChangedException exception) {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_ATTEMPT_CONTEXT_CHANGED,
                exception.getMessage());
    }

    /**
     * Translates an idempotency conflict (duplicate id) into a 409 response. The violation itself
     * (a check, a foreign key or the duplicate key) is only visible in the cause: the client answer
     * stays stable, but the log names the constraint so a misreported conflict does not cost another
     * diagnosis.
     * @param exception the integrity violation of the write
     * @return the response indicating that the challenge or attempt already
     *         exists
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ErrorApi> conflict(DataIntegrityViolationException exception) {
        Throwable root = exception;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        LOGGER.warn("DATA_INTEGRITY_VIOLATION handler=challenge cause={} message={}",
                root.getClass().getSimpleName(), root.getMessage());
        return build(HttpStatus.CONFLICT, PracticalErrorCode.CONFLICT, "The challenge or attempt already exists");
    }

    /**
     * Translates {@link AttemptAlreadyExecutedException} into a 409
     * response.
     * @param exception the exception thrown
     * @return the response indicating that the attempt was already sent
     *         to the sandbox
     */
    @ExceptionHandler(AttemptAlreadyExecutedException.class)
    ResponseEntity<ErrorApi> conflict(AttemptAlreadyExecutedException exception) {
        return build(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_ATTEMPT_ALREADY_EXECUTED, exception.getMessage());
    }

    /**
     * Translates a professor without an active Git account or a usable author
     * email into a 422. It is a business prerequisite, so the answer does not
     * expose the upstream identity detail.
     * @return the response naming the missing professor Git identity
     */
    @ExceptionHandler(ProfessorGitNotConfiguredException.class)
    ResponseEntity<ErrorApi> professorGitNotConfigured() {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED,
                "The professor has no Git account configured for authoring");
    }

    /**
     * Translates an unavailable or malformed Users professor identity response
     * into a retryable 503. It is a dependency failure, never a missing account,
     * so the internal cause is not exposed.
     * @return the response naming the identity dependency
     */
    @ExceptionHandler(ProfessorIdentityUnavailableException.class)
    ResponseEntity<ErrorApi> professorIdentityUnavailable() {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "identity-unavailable", "The professor identity could not be resolved",
                Map.of("dependency", "identity"));
    }

    /**
     * Translates a repository name that cannot be derived from the trusted
     * challenge data into a 422 with a sanitized detail.
     * @return the response naming the invalid repository name
     */
    @ExceptionHandler(InvalidRepositoryNameException.class)
    ResponseEntity<ErrorApi> invalidRepositoryName() {
        return build(HttpStatus.UNPROCESSABLE_ENTITY, PracticalErrorCode.PRACTICAL_REPOSITORY_NAME_INVALID,
                "The repository name cannot be derived from the challenge data");
    }

    /**
     * Translates a template save without its mandatory commit message into the
     * common validation problem, with {@code commit_message} as the invalid field.
     * @return the 400 validation response
     */
    @ExceptionHandler(InvalidCommitMessageException.class)
    ResponseEntity<ErrorApi> invalidCommitMessage() {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                PracticalErrorCode.VALIDATION_ERROR.legacySlug(), HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The submitted data is not valid. commit_message: The commit message is required",
                Map.of(), List.of(ErrorFieldApi.builder().field("commit_message")
                        .code(PracticalErrorCode.VALIDATION_REQUIRED.code()).params(Map.of()).build()));
    }

    /**
     * Translates {@link SandboxUnavailableException} into a 503 response.
     * @param exception the exception thrown
     * @return the response indicating the sandbox is not available
     */
    @ExceptionHandler(SandboxUnavailableException.class)
    ResponseEntity<ErrorApi> serviceUnavailable(SandboxUnavailableException exception) {
        return ProblemResponses.coded(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.SERVICE_UNAVAILABLE,
                "sandbox-unavailable", exception.getMessage(), Map.of("dependency", "sandbox"));
    }

    /**
     * Translates an unexpected internal state error into a 500 response.
     * @param exception the exception thrown
     * @return the response with a fixed generic message; the real error is only logged
     */
    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<ErrorApi> internalError(IllegalStateException exception) {
        LOGGER.error("Unexpected internal state while handling a request", exception);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, PracticalErrorCode.INTERNAL_ERROR, GENERIC_INTERNAL_DETAIL);
    }
}
