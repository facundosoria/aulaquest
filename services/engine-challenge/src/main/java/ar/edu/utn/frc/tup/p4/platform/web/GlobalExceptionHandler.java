package ar.edu.utn.frc.tup.p4.platform.web;

import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationRejectedException;
import ar.edu.utn.frc.tup.p4.shared.error.ArchivedChallengeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptBusinessException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalArchiveException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCategoryNotAllowedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptCooldownActiveException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.ChallengeVersionNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.GradingPlanModeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.IncompleteChallengeException;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import ar.edu.utn.frc.tup.p4.shared.error.OrganizationContextMissingException;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidStateTransitionException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PublicationFreezeConflictException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.StaleVersionException;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import ar.edu.utn.frc.tup.p4.shared.error.IdempotencyKeyConflictException;
import jakarta.servlet.http.HttpServletRequest;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Translates application failures into sanitized RFC 9457 problem details. */
// GodClass: a table of independent handlers; one advice keeps their order.
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize", "PMD.GodClass"})
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** Incident logger; internal exception stack traces never leak into responses. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Fixed detail for malformed or invalid requests. */
    private static final String INVALID_REQUEST = "The request is invalid.";

    /** Fixed detail for authorization failures, shared with the permission starter. */
    static final String ACCESS_DENIED =
            "You do not have permission for this operation.";

    /** Contract parameter naming the dependency that failed. */
    private static final String DEPENDENCY = "dependency";

    /** Fixed detail for conflicts with current state. */
    private static final String RESOURCE_CONFLICT =
            "The request conflicts with the current resource state.";

    /** Contract parameter naming the refusal reason. */
    private static final String REASON = "reason";

    /** MDC key holding the request identifier written by the request log filter. */
    private static final String REQUEST_ID = "requestId";

    /** Shared RFC 9457 response factory. */
    private final ProblemDetailsFactory problems;

    /** Creates the global exception translator.
     * @param factory shared RFC 9457 response factory
     */
    public GlobalExceptionHandler(ProblemDetailsFactory factory) {
        this.problems = factory;
    }

    /** Forwards a validated problem returned by Tema 05 without recoding its cause.
     * @param exception validated upstream problem
     * @param request original client request
     * @return problem response with the original members, retry hint and request id
     */
    @ExceptionHandler(PracticalAttemptProblemException.class)
    public ResponseEntity<ProblemDetail> handlePracticalProblem(
            PracticalAttemptProblemException exception, HttpServletRequest request) {
        ProblemDetail problem = exception.getProblem();
        problems.addRequestId(problem, request);
        return problems.entity(problem, exception.getRetryAfter());
    }

    /** Handles stable attempt and integration business errors.
     * @param exception typed business error
     * @param request original client request
     * @return sanitized problem response
     */
    @ExceptionHandler(AttemptBusinessException.class)
    public ResponseEntity<ProblemDetail> handleAttemptBusiness(
            AttemptBusinessException exception, HttpServletRequest request) {
        HttpStatus status = exception.getStatus();
        if (status == HttpStatus.SERVICE_UNAVAILABLE || exception instanceof ChallengeUnavailableException) {
            String cause = exception.getCause() == null
                    ? "none" : downstreamCause(exception.getCause());
            if (exception instanceof ChallengeUnavailableException unavailable) {
                LOGGER.warn("{} requestId={} path={} challengeId={} status={} archivedAt={} cause={}",
                        exception.getCode(), MDC.get(REQUEST_ID), request.getRequestURI(),
                        unavailable.getChallengeId(), unavailable.getChallengeStatus(), unavailable.getArchivedAt(), cause);
            } else {
                LOGGER.warn("{} requestId={} path={} cause={}", exception.getCode(),
                        MDC.get(REQUEST_ID), request.getRequestURI(), cause);
            }
        }
        String type = status == HttpStatus.SERVICE_UNAVAILABLE
                ? "service-unavailable" : slug(exception.getCode());
        // A failed dependency answers the generic code of its status and names the dependency.
        Optional<String> dependency = EngineErrorCode.dependencyOf(exception.getCode());
        if (dependency.isPresent()) {
            return problem(status, type, status.getReasonPhrase(), detailFor(status), request,
                    EngineErrorCode.forStatus(status), Map.of(DEPENDENCY, dependency.get()));
        }
        Map<String, ?> params = exception instanceof ChallengeUnavailableException unavailable
                && unavailable.getChallengeStatus() != null
                ? Map.of("challenge_status", unavailable.getChallengeStatus().name()) : Map.of();
        return problem(status, type, status.getReasonPhrase(), detailFor(status), request,
                EngineErrorCode.forBusiness(exception.getCode(), status), params);
    }

    /** Handles a rejected or unverifiable practical-authoring preflight.
     * @param exception confirmed rejection or dependency failure
     * @param request original client request
     * @return stable 422 rejection or sanitized 503 dependency problem
     */
    @ExceptionHandler(PracticalAuthoringEligibilityException.class)
    public ResponseEntity<ProblemDetail> handlePracticalAuthoringEligibility(
            PracticalAuthoringEligibilityException exception, HttpServletRequest request) {
        HttpStatus status = exception.getStatus();
        boolean unavailable = status == HttpStatus.SERVICE_UNAVAILABLE;
        if (unavailable) {
            String cause = exception.getCause() == null
                    ? "none" : downstreamCause(exception.getCause());
            LOGGER.warn("{} requestId={} path={} cause={}", exception.getCode(),
                    MDC.get(REQUEST_ID), request.getRequestURI(), cause);
        }
        String type = unavailable ? "service-unavailable" : "professor-git-not-configured";
        if (!unavailable && PracticalAuthoringEligibilityException.COURSE_GIT_NOT_CONFIGURED
                .equals(exception.getCode())) {
            type = "course-git-not-configured";
        }
        ProblemDetail problem = problems.create(status, type,
                status.getReasonPhrase(), exception.getMessage(), request,
                EngineErrorCode.forStatus(status),
                unavailable ? Map.of(DEPENDENCY, "practical") : Map.of());
        problem.setProperty(ProblemDetailsFactory.CODE, exception.getCode());
        return response(problem);
    }

    /** Includes Tema 04 refusal reasons in the stable conflict response.
     * @param exception archival refusal or dependency failure
     * @param request original request
     * @return problem response
     */
    @ExceptionHandler(TheoreticalArchiveException.class)
    public ResponseEntity<ProblemDetail> handleTheoreticalArchive(
            TheoreticalArchiveException exception, HttpServletRequest request) {
        if (exception.getStatus() != HttpStatus.CONFLICT) {
            return handleAttemptBusiness(exception, request);
        }
        return problem(HttpStatus.CONFLICT, "theoretical-archive-not-allowed",
                "Theoretical challenge cannot be archived", exception.getMessage(), request,
                EngineErrorCode.ENGINE_THEORETICAL_ARCHIVE_NOT_ALLOWED,
                Map.of("reasons", exception.getReasons()));
    }

    /** Handles a cooldown refusal and tells the client when a new attempt can be opened.
     * @param exception cooldown error carrying the typed availability instant
     * @param request original client request
     * @return conflict problem with an available_at extension
     */
    @ExceptionHandler(AttemptCooldownActiveException.class)
    public ResponseEntity<ProblemDetail> handleCooldownActive(
            AttemptCooldownActiveException exception, HttpServletRequest request) {
        String availableAt = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                exception.getAvailableAt().atOffset(ZoneOffset.UTC));
        ProblemDetail problem = problems.create(exception.getStatus(), slug(exception.getCode()),
                exception.getStatus().getReasonPhrase(),
                "The next attempt can be opened from " + availableAt + ".", request,
                EngineErrorCode.forBusiness(exception.getCode(), exception.getStatus()),
                Map.of("availableAt", availableAt));
        problem.setProperty("available_at", availableAt);
        return response(problem);
    }

    /** Handles an attempt type the challenge does not admit, naming the refused type.
     * @param exception refusal carrying the typed attempt category
     * @param request original client request
     * @return conflict problem
     */
    @ExceptionHandler(AttemptCategoryNotAllowedException.class)
    public ResponseEntity<ProblemDetail> handleCategoryNotAllowed(
            AttemptCategoryNotAllowedException exception, HttpServletRequest request) {
        Map<String, Object> params = new LinkedHashMap<>();
        if (exception.getCategory() != null) {
            params.put("category", exception.getCategory().name());
        }
        if (exception.getReason() != null && !exception.getReason().isBlank()) {
            params.put(REASON, exception.getReason());
        }
        ProblemDetail problem = problems.create(exception.getStatus(), slug(exception.getCode()),
                exception.getStatus().getReasonPhrase(),
                "This challenge does not allow " + exception.getCategory() + " attempts.", request,
                EngineErrorCode.forBusiness(exception.getCode(), exception.getStatus()),
                params);
        if (exception.getReason() != null && !exception.getReason().isBlank()) {
            problem.setProperty(REASON, exception.getReason());
        }
        return response(problem);
    }

    /** Handles a reservation Accounting refused and names the refusal reason.
     * @param exception refusal carrying the raw Accounting reason
     * @param request original client request
     * @return conflict problem with a reason extension
     */
    @ExceptionHandler(AccountingReservationRejectedException.class)
    public ResponseEntity<ProblemDetail> handleReservationRejected(
            AccountingReservationRejectedException exception, HttpServletRequest request) {
        ProblemDetail problem = problems.create(exception.getStatus(), slug(exception.getCode()),
                exception.getStatus().getReasonPhrase(),
                "Accounting rejected the reservation for this attempt.", request,
                EngineErrorCode.forBusiness(exception.getCode(), exception.getStatus()),
                optional(REASON, exception.getReason()));
        problem.setProperty(REASON, exception.getReason());
        return response(problem);
    }

    /** Handles unavailable Courses operations.
     * @param exception downstream availability failure
     * @param request original client request
     * @return service-unavailable problem
     */
    @ExceptionHandler(CourseServiceUnavailableException.class)
    public ResponseEntity<ProblemDetail> handleCourseServiceUnavailable(
            CourseServiceUnavailableException exception, HttpServletRequest request) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable",
                "Service unavailable", detailFor(HttpStatus.SERVICE_UNAVAILABLE), request,
                EngineErrorCode.SERVICE_UNAVAILABLE, Map.of(DEPENDENCY, "courses"));
    }

    /** Handles domain validation failures and exposes the failing field.
     * @param exception validation failure
     * @param request original client request
     * @return validation problem with a violations extension
     */
    @ExceptionHandler(ValidationException.class)
    public ResponseEntity<ProblemDetail> handleValidation(
            ValidationException exception, HttpServletRequest request) {
        ProblemDetail problem = problems.create(
                HttpStatus.BAD_REQUEST,
                "validation-failed",
                "Validation failed",
                INVALID_REQUEST,
                request,
                exception.getCode(),
                exception.getCode() == EngineErrorCode.VALIDATION_ERROR ? Map.of() : exception.getParams());
        String field = WireFieldNames.snakeCase(exception.getField());
        problem.setProperty("violations",
                List.of(entry(field, WireFieldNames.message(exception.getMessage(), exception.getField(), field),
                        null)));
        problem.setProperty(ProblemDetailsFactory.ERRORS, ValidationErrors.of(exception));
        return response(problem);
    }

    /** Handles reuse of a creation key with different content.
     * @param exception the conflict
     * @param request original client request
     * @return 409 with the stable error code ENGINE_IDEMPOTENCY_KEY_REUSED
     */
    @ExceptionHandler(IdempotencyKeyConflictException.class)
    public ResponseEntity<ProblemDetail> handleIdempotencyConflict(
            IdempotencyKeyConflictException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "idempotency-key-reused", "Idempotency key reused",
                exception.getMessage(), request, EngineErrorCode.ENGINE_IDEMPOTENCY_KEY_REUSED, Map.of());
    }

    /** Handles authorization failures raised by domain services.
     * @param exception authorization failure
     * @param request original client request
     * @return access-denied problem
     */
    @ExceptionHandler({ChallengeOwnershipException.class, CourseAccessDeniedException.class})
    public ResponseEntity<ProblemDetail> handleAccessDenied(
            RuntimeException exception, HttpServletRequest request) {
        EngineErrorCode code = exception instanceof ChallengeOwnershipException
                ? EngineErrorCode.ENGINE_CHALLENGE_NOT_OWNER : EngineErrorCode.ENGINE_COURSE_ACCESS_DENIED;
        return problem(HttpStatus.FORBIDDEN, "access-denied", "Access denied",
                ACCESS_DENIED, request, code, Map.of());
    }

    /** Handles authorization failures raised by Spring method security.
     * @param exception authorization failure
     * @param request original client request
     * @return access-denied problem
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleSpringAccessDenied(
            AccessDeniedException exception, HttpServletRequest request) {
        return problem(HttpStatus.FORBIDDEN, "access-denied", "Access denied",
                ACCESS_DENIED, request);
    }

    /** Handles a practical publication freeze that cannot proceed.
     * @param exception freeze conflict
     * @param request original client request
     * @return conflict problem
     */
    @ExceptionHandler(PublicationFreezeConflictException.class)
    public ResponseEntity<ProblemDetail> handlePublicationFreezeConflict(
            PublicationFreezeConflictException exception, HttpServletRequest request) {
        return problem(exception.getReason().status(), "publication-freeze-conflict", "Publication freeze refused",
                "The practical publication cannot be frozen: " + exception.getReason() + ".", request,
                exception.getReason().publicCode(), Map.of());
    }

    /** Handles publication of a challenge whose grading plan needs the automatic grading mode.
     * @param exception mode conflict
     * @param request original client request
     * @return conflict problem with its own type
     */
    @ExceptionHandler(GradingPlanModeConflictException.class)
    public ResponseEntity<ProblemDetail> handleGradingPlanModeConflict(
            GradingPlanModeConflictException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "grading-plan-mode-conflict", "Grading plan needs automatic grading",
                exception.getMessage(), request, EngineErrorCode.ENGINE_GRADING_PLAN_MODE_CONFLICT, Map.of());
    }

    /** Handles publication of an incomplete challenge.
     * @param exception incomplete challenge failure
     * @param request original client request
     * @return conflict problem
     */
    @ExceptionHandler(IncompleteChallengeException.class)
    public ResponseEntity<ProblemDetail> handleIncompleteChallenge(
            IncompleteChallengeException exception, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, "incomplete-challenge", "Incomplete challenge",
                "The challenge is incomplete and cannot be published.", request,
                EngineErrorCode.ENGINE_CHALLENGE_INCOMPLETE, optional("reason", exception.getReason()));
    }

    /** Handles missing challenge resources.
     * @param exception missing resource failure
     * @param request original client request
     * @return not-found problem
     */
    @ExceptionHandler(ChallengeVersionNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleResourceNotFound(
            RuntimeException exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "resource-not-found", "Resource not found",
                "The requested resource was not found.", request,
                EngineErrorCode.ENGINE_CHALLENGE_VERSION_NOT_FOUND, Map.of());
    }

    /** Handles a course cohort that does not exist in the requester's organization.
     * @param exception missing course failure
     * @param request original client request
     * @return not-found problem
     */
    @ExceptionHandler(CourseNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleCourseNotFound(
            CourseNotFoundException exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "resource-not-found", "Resource not found",
                "The requested resource was not found.", request, EngineErrorCode.NOT_FOUND, Map.of());
    }

    /** Handles optimistic edit conflicts.
     * @param exception edit conflict
     * @param request original client request
     * @return conflict problem
     */
    @ExceptionHandler({ArchivedChallengeConflictException.class, StaleVersionException.class})
    public ResponseEntity<ProblemDetail> handleEditConflict(
            RuntimeException exception, HttpServletRequest request) {
        EngineErrorCode code = exception instanceof ArchivedChallengeConflictException
                ? EngineErrorCode.ENGINE_CHALLENGE_ARCHIVED : EngineErrorCode.ENGINE_CHALLENGE_STALE_VERSION;
        return problem(HttpStatus.CONFLICT, "edit-conflict", "Edit conflict",
                RESOURCE_CONFLICT, request, code, Map.of());
    }

    /** Handles bean-validation failures and exposes safe field violations.
     * @param exception validation result
     * @param request original client request
     * @return validation problem with a violations extension
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleFieldValidation(
            MethodArgumentNotValidException exception, HttpServletRequest request) {
        ProblemDetail problem = problems.create(
                HttpStatus.BAD_REQUEST,
                "validation-failed",
                "Validation failed",
                INVALID_REQUEST,
                request,
                EngineErrorCode.VALIDATION_ERROR,
                Map.of());
        List<Map<String, String>> violations = new ArrayList<>();
        List<Map<String, Object>> errors = new ArrayList<>();
        Class<?> body = exception.getParameter().getParameterType();
        for (FieldError error : exception.getBindingResult().getFieldErrors()) {
            violations.add(violation(error, body));
            errors.add(ValidationErrors.of(error, body));
        }
        for (ObjectError error : exception.getBindingResult().getGlobalErrors()) {
            violations.add(violation(error));
            errors.add(ValidationErrors.of(error));
        }
        problem.setProperty("violations", violations);
        problem.setProperty(ProblemDetailsFactory.ERRORS, errors);
        return response(problem);
    }

    /** Handles invalid challenge-state transitions.
     * @param exception invalid transition
     * @param request original client request
     * @return conflict problem
     */
    @ExceptionHandler(InvalidStateTransitionException.class)
    public ResponseEntity<ProblemDetail> handleInvalidTransition(
            InvalidStateTransitionException exception, HttpServletRequest request) {
        LOGGER.warn("INVALID_STATE_TRANSITION requestId={} path={} resourceId={} from={} to={}",
                MDC.get(REQUEST_ID), request.getRequestURI(), pathResourceId(request),
                exception.getFrom(), exception.getTo());
        return problem(HttpStatus.CONFLICT, "invalid-state-transition",
                "Invalid state transition", RESOURCE_CONFLICT, request,
                EngineErrorCode.ENGINE_INVALID_STATE_TRANSITION,
                Map.of("from", exception.getFrom().name(), "to", exception.getTo().name()));
    }

    private static Object pathResourceId(HttpServletRequest request) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        return variables instanceof Map<?, ?> map ? map.get("id") : null;
    }

    /** Handles an invalid identity propagated to application code.
     * @param exception invalid identity
     * @param request original client request
     * @return unauthenticated problem
     */
    @ExceptionHandler(InvalidIdentityException.class)
    public ResponseEntity<ProblemDetail> handleInvalidIdentity(
            InvalidIdentityException exception, HttpServletRequest request) {
        return problem(HttpStatus.UNAUTHORIZED, "not-authenticated", "Not authenticated",
                "A valid identity is required for this request.", request);
    }

    /** Handles MVC parameter constraints without disclosing rejected values.
     * @param exception MVC validation failure
     * @param request original client request
     * @return invalid-request problem, or server error for invalid return values
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ProblemDetail> handleParameterValidation(
            HandlerMethodValidationException exception, HttpServletRequest request) {
        if (exception.isForReturnValue()) {
            return handleUnexpected(exception, request);
        }
        ProblemDetail problem = problems.create(HttpStatus.BAD_REQUEST, "validation-failed", "Validation failed",
                INVALID_REQUEST, request, EngineErrorCode.VALIDATION_ERROR, Map.of());
        problem.setProperty(ProblemDetailsFactory.ERRORS, ValidationErrors.of(exception));
        return response(problem);
    }

    /** Handles malformed JSON, missing parameters and invalid parameter types.
     * @param exception malformed request failure
     * @param request original client request
     * @return invalid-request problem
     */
    @ExceptionHandler({HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ProblemDetail> handleMalformedRequest(
            Exception exception, HttpServletRequest request) {
        ProblemDetail problem = problems.create(HttpStatus.BAD_REQUEST, "invalid-request", "Invalid request",
                INVALID_REQUEST, request, EngineErrorCode.BAD_REQUEST, Map.of());
        if (exception instanceof MissingServletRequestParameterException missing) {
            problem.setProperty(ProblemDetailsFactory.ERRORS,
                    List.of(ValidationErrors.required(missing.getParameterName())));
        } else if (exception instanceof MethodArgumentTypeMismatchException mismatch) {
            problem.setProperty(ProblemDetailsFactory.ERRORS,
                    List.of(ValidationErrors.invalidFormat(mismatch.getName())));
        }
        return response(problem);
    }

    /** Handles requests whose accepted response formats are unavailable.
     * @param exception unacceptable response media type
     * @param request original client request
     * @return not-acceptable problem
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ProblemDetail> handleNotAcceptable(
            HttpMediaTypeNotAcceptableException exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_ACCEPTABLE, "not-acceptable", "Not acceptable",
                "The requested response media type is not supported.", request);
    }

    /** Handles request bodies encoded with an unsupported media type.
     * @param exception unsupported request media type
     * @param request original client request
     * @return unsupported-media-type problem
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleUnsupportedMediaType(
            HttpMediaTypeNotSupportedException exception, HttpServletRequest request) {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "unsupported-media-type",
                "Unsupported media type",
                "The request media type is not supported.", request);
    }

    /** Handles unsupported HTTP methods.
     * @param exception unsupported method failure
     * @param request original client request
     * @return method-not-allowed problem
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotAllowed(
            HttpRequestMethodNotSupportedException exception, HttpServletRequest request) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("method", exception.getMethod());
        if (exception.getSupportedMethods() != null) {
            params.put("allowed", List.of(exception.getSupportedMethods()));
        }
        return problem(HttpStatus.METHOD_NOT_ALLOWED, "method-not-allowed",
                "Method not allowed", "The requested HTTP method is not supported.", request,
                EngineErrorCode.METHOD_NOT_ALLOWED, params);
    }

    /** Handles paths with no resource, and person requests with no organization.
     * Both share one body, so a missing organization reveals nothing.
     * @param exception missing path or organization failure
     * @param request original client request
     * @return route-not-found problem
     */
    @ExceptionHandler({NoResourceFoundException.class, OrganizationContextMissingException.class})
    public ResponseEntity<ProblemDetail> handleRouteNotFound(
            Exception exception, HttpServletRequest request) {
        return problem(HttpStatus.NOT_FOUND, "route-not-found", "Route not found",
                "The requested route does not exist.", request, EngineErrorCode.ROUTE_NOT_FOUND, Map.of());
    }

    /** Handles unexpected failures without exposing internal exception details.
     * @param exception unexpected failure
     * @param request original client request
     * @return unexpected-error problem
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(
            Exception exception, HttpServletRequest request) {
        LOGGER.error("UNEXPECTED_ERROR requestId={} path={}",
                MDC.get(REQUEST_ID), request.getRequestURI(), exception);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, "unexpected-error",
                "Unexpected error", "An unexpected error occurred.", request);
    }

    private ResponseEntity<ProblemDetail> problem(
            HttpStatus status,
            String type,
            String title,
            String detail,
            HttpServletRequest request) {
        return problems.response(status, type, title, detail, request);
    }

    private ResponseEntity<ProblemDetail> problem(
            HttpStatus status,
            String type,
            String title,
            String detail,
            HttpServletRequest request,
            EngineErrorCode code,
            Map<String, ?> params) {
        return problems.response(status, type, title, detail, request, code, params);
    }

    /**
     * A single named parameter, or none when its value is missing or blank.
     *
     * @param name parameter name in camelCase
     * @param value parameter value, possibly missing
     * @return parameters of the problem
     */
    static Map<String, Object> optional(String name, String value) {
        return value == null || value.isBlank() ? Map.of() : Map.of(name, value);
    }

    private ResponseEntity<ProblemDetail> response(ProblemDetail problem) {
        return problems.entity(problem);
    }

    private Map<String, String> violation(FieldError error, Class<?> body) {
        String field = WireFieldNames.of(body, error.getField());
        return entry(field, WireFieldNames.message(text(error.getDefaultMessage()), error.getField(), field),
                error.getCode());
    }

    private Map<String, String> violation(ObjectError error) {
        return entry(error.getObjectName(), text(error.getDefaultMessage()), error.getCode());
    }

    // rejected_value stays in the entry for the frontend, always null: the user's input is never echoed.
    private Map<String, String> entry(String field, String message, String code) {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("field", field == null ? "" : field);
        values.put("message", message == null ? "Invalid value" : message);
        values.put("code", code);
        values.put("rejected_value", null);
        return values;
    }

    private String downstreamCause(Throwable failure) {
        Throwable rootCause = failure;
        while (rootCause.getCause() != null && !rootCause.getCause().equals(rootCause)) {
            rootCause = rootCause.getCause();
        }
        String cause = rootCause.getClass().getSimpleName();
        if (rootCause instanceof RestClientResponseException responseException) {
            return cause + " status=" + responseException.getStatusCode().value();
        }
        return cause;
    }

    private String text(String message) {
        return message == null ? "Invalid value" : message;
    }

    private String slug(String code) {
        return code.toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private String detailFor(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> INVALID_REQUEST;
            case UNAUTHORIZED -> "A valid identity is required for this request.";
            case FORBIDDEN -> ACCESS_DENIED;
            case NOT_FOUND -> "The requested resource was not found.";
            case CONFLICT -> RESOURCE_CONFLICT;
            case SERVICE_UNAVAILABLE -> "A required service is temporarily unavailable.";
            default -> "The request could not be processed.";
        };
    }
}
