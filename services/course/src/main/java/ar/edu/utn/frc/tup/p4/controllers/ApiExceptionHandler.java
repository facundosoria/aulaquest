package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.clients.BackofficeParameterException;
import ar.edu.utn.frc.tup.p4.clients.GitHubAppInstallationVerificationException;
import ar.edu.utn.frc.tup.p4.configs.StrictSectionSettingsPayloadHandler;
import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.exceptions.CourseException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseImportRateLimitedException;
import ar.edu.utn.frc.tup.p4.exceptions.FieldValidationException;
import ar.edu.utn.frc.tup.p4.security.AgentContext;
import ar.edu.utn.frc.tup.p4.security.OrganizationScopeException;
import ar.edu.utn.frc.tup.p4.services.NameConflictException;
import ar.edu.utn.frc.tup.p4.services.attendance.AttendanceRuleException;
import ar.edu.utn.frc.tup.p4.services.courseBase.CourseBaseConflictException;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CohortArchiveConflictException;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationStatusException;
import ar.edu.utn.frc.tup.p4.services.studentRoster.RosterDuplicateException;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.NoArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingPathVariableException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.databind.exc.PropertyBindingException;
import tools.jackson.databind.exc.InvalidFormatException;

import java.net.URI;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Converts expected API exceptions into the platform error contract: every
 * rejection answers {@code application/problem+json} with a stable {@code code}
 * under the platform vocabulary. A client branches on {@code code}, never on the
 * HTTP status, the title or {@code type}.
 *
 * <p>The RFC 9457 members ({@code type}, {@code title}, {@code status},
 * {@code detail}, {@code instance}) are built by {@link ProblemResponses}, which
 * also adds the contract members {@code code} (the stable error identifier),
 * {@code params} (the values the frontend interpolates) and {@code timestamp},
 * plus two legacy members kept for compatibility: {@code type} (a stable type
 * URI, though no longer the identifier a client branches on) and {@code message}
 * (the same text as {@code detail}). Validation failures also carry
 * {@code errors}, a list of {@code {field, code, params, message}} entries the
 * frontend maps to form fields, and {@code request_id} echoes the
 * {@code X-Request-Id} the API Gateway sent.
 *
 * <p>Business rule failures arrive already wrapped in a
 * {@link ResponseStatusException} thrown by the services.
 */
@RestControllerAdvice
@NoArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class ApiExceptionHandler {

    /** Detail for a concurrent change of a course content. */
    private static final String CONTENT_CONFLICT =
            "Content was modified; reload before applying your changes again";

    /** Detail for a concurrent change of a course section. */
    private static final String SECTION_CONFLICT =
            "Section was modified; reload before applying your changes again";

    /** Detail for a concurrent change of any other resource. */
    private static final String RESOURCE_CONFLICT =
            "The resource was modified; reload before applying your changes again";

    /** Logger for the unhandled failures that reach the catch-all handler. */
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);

    /** Problem property that carries the per-field validation errors. */
    private static final String ERRORS_PROPERTY = "errors";

    /** SQL state of a unique index violation (PostgreSQL and H2). */
    private static final String UNIQUE_VIOLATION_STATE = "23505";

    /** Message used when the request body cannot be parsed at all. */
    private static final String UNREADABLE_BODY =
            "Request body is malformed or carries an invalid value";

    /** Message used when the request path matches no endpoint. */
    private static final String UNKNOWN_ROUTE = "No endpoint matches the requested path";

    /** Message used when the mapping omits a path variable the handler declares. */
    private static final String MISSING_PATH_VARIABLE =
            "The endpoint mapping does not provide the declared path variable";

    /** Message used when an exception the advice does not expect is thrown. */
    private static final String UNEXPECTED_ERROR =
            "An unexpected error occurred; the request could not be completed";

    /** Legacy problem member that carries the machine-readable code. */
    private static final String CODE_PROPERTY = "code";

    /** Message used when the caller is not authenticated. */
    private static final String NOT_AUTHENTICATED = "Authentication is required";

    /** Message used when the caller is authenticated but lacks the grant. */
    private static final String ACCESS_DENIED = "Access is denied";

    /**
     * Reports optimistic conflicts using the regular API error contract.
     *
     * @param exception rejected concurrent database write
     * @param request current request, for instance and request id
     * @return conflict problem that asks the caller to reload
     */
    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ProblemDetail handleOptimisticConflict(OptimisticLockingFailureException exception,
            HttpServletRequest request) {
        String detail = conflictDetail(exception);
        // A section has its own code, so the client can tell the reorder or edit raced.
        if (SECTION_CONFLICT.equals(detail)) {
            return ProblemResponses.problem(HttpStatus.CONFLICT, ErrorTypes.CONFLICT,
                    CourseErrorCodeDto.COURSE_SECTION_CONCURRENT_MODIFICATION.getValue(), Map.of(), detail,
                    request);
        }
        return ProblemResponses.problem(HttpStatus.CONFLICT, ErrorTypes.CONFLICT, detail, request);
    }

    // Hibernate translates a stale entity with its JPA entity name, usually the
    // simple class name; Spring keeps it in getPersistentClassName(). Accept both
    // that name and the fully qualified one.
    private static String conflictDetail(OptimisticLockingFailureException exception) {
        if (!(exception instanceof ObjectOptimisticLockingFailureException lockingFailure)) {
            return RESOURCE_CONFLICT;
        }
        Class<?> persistentClass = lockingFailure.getPersistentClass();
        String persistentClassName = persistentClass == null
                ? lockingFailure.getPersistentClassName() : persistentClass.getName();
        if (matchesEntity(persistentClassName, CourseContent.class)) {
            return CONTENT_CONFLICT;
        }
        if (matchesEntity(persistentClassName, CourseSection.class)) {
            return SECTION_CONFLICT;
        }
        return RESOURCE_CONFLICT;
    }

    private static boolean matchesEntity(String persistentClassName, Class<?> entityType) {
        return entityType.getName().equals(persistentClassName)
                || entityType.getSimpleName().equals(persistentClassName);
    }

    /**
     * Handles a roster entry refused as a duplicate, like a duplicate CSV row.
     *
     * @param exception duplicate rejection, possibly wrapping the index violation
     * @param request current request, for instance and request id
     * @return clean error problem
     */
    @ExceptionHandler(RosterDuplicateException.class)
    public ProblemDetail handleRosterDuplicate(RosterDuplicateException exception,
            HttpServletRequest request) {
        HttpStatusCode status = exception.status();
        return ProblemResponses.problem(status, ErrorTypes.typeFor(status),
                CourseErrorCodeDto.COURSE_STUDENT_ALREADY_ENROLLED.getValue(), Map.of(), exception.getMessage(), request);
    }

    /**
     * Reports a calibration problem with its own stable code, so the client can
     * tell it apart from a business conflict.
     *
     * @param exception calibration failure
     * @param request current request, for instance and request id
     * @return problem carrying the calibration code
     */
    @ExceptionHandler(CalibrationStatusException.class)
    public ProblemDetail handleCalibrationStatus(CalibrationStatusException exception,
            HttpServletRequest request) {
        HttpStatusCode status = exception.getStatusCode();
        return ProblemResponses.problem(status, ErrorTypes.SERVICE_UNAVAILABLE, exception.getCode(),
                Map.of(), exception.getReason(), request);
    }

    /**
     * Handles errors with an explicit HTTP status.
     *
     * @param exception expected API exception
     * @param request current request, for instance and request id
     * @return clean error problem
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ProblemDetail handleResponseStatusException(ResponseStatusException exception,
            HttpServletRequest request) {
        HttpStatusCode status = exception.getStatusCode();
        String reason = exception.getReason();
        return ProblemResponses.problem(status, ErrorTypes.typeFor(status),
                reason == null ? status.toString() : reason, request);
    }

    /**
     * Returns the organization-specific RFC 9457 problem for a rejected service request.
     *
     * @param exception missing or conflicting service organization context
     * @param request current request, for instance and request id
     * @return forbidden problem with a stable organization type
     */
    @ExceptionHandler(OrganizationScopeException.class)
    public ProblemDetail handleOrganizationScopeException(OrganizationScopeException exception,
            HttpServletRequest request) {
        URI type = switch (exception.type()) {
            case MISMATCH -> ErrorTypes.ORGANIZATION_MISMATCH;
            case REQUIRED -> ErrorTypes.ORGANIZATION_REQUIRED;
        };
        return ProblemResponses.problem(HttpStatus.FORBIDDEN, type,
                CourseErrorCodeDto.FORBIDDEN.getValue(), Map.of(), exception.getMessage(), request);
    }

    /**
     * Maps parameter service failures to an upstream problem without exposing its response body.
     *
     * @param exception rejected request or unavailable service
     * @param request current request, for instance and request id
     * @return problem using the upstream 4xx status or a retryable 503
     */
    @ExceptionHandler(BackofficeParameterException.class)
    public ProblemDetail handleBackofficeParameterException(BackofficeParameterException exception,
            HttpServletRequest request) {
        HttpStatus status = exception.getStatus().is4xxClientError()
                ? exception.getStatus() : HttpStatus.SERVICE_UNAVAILABLE;
        String detail = status.is4xxClientError()
                ? "Backoffice rejected the parameter request"
                : "Backoffice is unavailable for parameter requests";
        return ProblemResponses.problem(status, ErrorTypes.typeFor(status), detail, request);
    }

    /**
     * Handles a business rejection that carries its own stable error code and
     * interpolation params, so the caller branches on the specific reason rather
     * than on the generic status.
     *
     * @param exception business rejection carrying status, code, params and detail
     * @param request current request, for instance and request id
     * @return problem whose code identifies the business cause
     */
    @ExceptionHandler(CourseException.class)
    public ProblemDetail handleCourseException(CourseException exception, HttpServletRequest request) {
        ProblemDetail body = ProblemResponses.problem(exception.getStatus(),
                ErrorTypes.typeFor(exception.getStatus()), exception.getCode().getValue(), exception.getParams(),
                exception.getDetail(), request);
        if (AgentContext.isAgent() && exception.getCode().getValue().startsWith("COURSE_IMPORT_")) {
            // An agent never receives the document of an import, not even inside an error.
            body.setProperty("payload", null);
        }
        return body;
    }

    /**
     * A GitHub rate limit met by a course import step: the problem carries
     * {@code retry_after_seconds} and the same value travels as Retry-After, so the
     * orchestrator backs off for exactly what GitHub asked.
     *
     * @param exception rate limited import step
     * @param request current request, for instance and request id
     * @return 429 problem with Retry-After
     */
    @ExceptionHandler(CourseImportRateLimitedException.class)
    public ResponseEntity<ProblemDetail> handleCourseImportRateLimited(CourseImportRateLimitedException exception,
            HttpServletRequest request) {
        return ResponseEntity.status(exception.getStatus())
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(handleCourseException(exception, request));
    }

    /**
     * Reports the outcome of verifying a GitHub App installation with Practical
     * Challenges. The stable machine code and the safe local detail come from
     * the verification exception, never from the upstream response, and a
     * positive Retry-After is propagated so a temporary provider failure can be
     * retried deliberately.
     *
     * @param exception verification rejection carrying status, code, detail and retryability
     * @param request current request, for instance and request id
     * @return problem with the verification status, code and optional Retry-After
     */
    @ExceptionHandler(GitHubAppInstallationVerificationException.class)
    public ResponseEntity<ProblemDetail> handleGitHubAppInstallationVerification(
            GitHubAppInstallationVerificationException exception, HttpServletRequest request) {
        HttpStatus status = exception.getStatus() == null ? HttpStatus.BAD_GATEWAY : exception.getStatus();
        String detail = exception.getMessage();
        if (detail == null || detail.isBlank()) {
            detail = "GitHub App installation verification failed";
        }
        ProblemDetail body = ProblemResponses.problem(status, ErrorTypes.typeFor(status),
                exception.getCode(), Map.of(), detail, request);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(status);
        String retryAfter = exception.getRetryAfter();
        if (retryAfter != null && !retryAfter.isBlank()) {
            response.header(HttpHeaders.RETRY_AFTER, retryAfter.trim());
        }
        return response.body(body);
    }

    /**
     * Reports a broken attendance rule, keeping the type of its status.
     * The stable rule code travels verbatim in {@code code}.
     *
     * @param exception attendance rule rejection
     * @param request current request, for instance and request id
     * @return problem whose code is the stable rule code
     */
    @ExceptionHandler(AttendanceRuleException.class)
    public ProblemDetail handleAttendanceRule(AttendanceRuleException exception, HttpServletRequest request) {
        HttpStatusCode status = exception.getStatusCode();
        ProblemDetail body = ProblemResponses.problem(status, ErrorTypes.typeFor(status),
                exception.getReason(), request);
        body.setProperty(CODE_PROPERTY, exception.getCode());
        return body;
    }

    /**
     * Reports which name is taken, as the type slug and verbatim in code.
     * @param exception rejection carrying which name is taken
     * @param request current request, for instance and request id
     * @return conflict problem whose type and code identify the taken name
     */
    @ExceptionHandler(NameConflictException.class)
    public ProblemDetail handleNameConflict(NameConflictException exception,
            HttpServletRequest request) {
        return conflictProblem(exception.getConflictCode().name(), exception.getReason(), request);
    }

    /**
     * Reports why a Course Base operation was rejected, as the type slug and verbatim in code.
     * @param exception rejection carrying its reason
     * @param request current request, for instance and request id
     * @return conflict problem whose type and code identify the reason
     */
    @ExceptionHandler(CourseBaseConflictException.class)
    public ProblemDetail handleCourseBaseConflict(CourseBaseConflictException exception,
            HttpServletRequest request) {
        return conflictProblem(exception.getConflictCode().getValue(), exception.getReason(), request);
    }

    /**
     * Reports why a Course Cohort cannot be archived: the reason travels both as
     * the kebab-case slug of the type and verbatim in code, so a client branches
     * on the specific reason instead of the generic conflict.
     *
     * @param exception archive rejection carrying its reason
     * @param request current request, for instance and request id
     * @return conflict problem whose type and code identify the archive reason
     */
    @ExceptionHandler(CohortArchiveConflictException.class)
    public ProblemDetail handleCohortArchiveConflict(CohortArchiveConflictException exception,
            HttpServletRequest request) {
        ProblemDetail body = conflictProblem(exception.getConflictCode().getValue(), exception.getReason(), request);
        if (exception.getPendingCount() != null) {
            body.setProperty("pending_count", exception.getPendingCount());
        }
        if (exception.getOldestPendingAt() != null) {
            body.setProperty("oldest_pending_at", exception.getOldestPendingAt().toInstant().toString());
        }
        return body;
    }

    private static ProblemDetail conflictProblem(String reason, String detail, HttpServletRequest request) {
        ProblemDetail body = ProblemResponses.problem(HttpStatus.CONFLICT, ErrorTypes.conflictOf(reason),
                detail, request);
        body.setProperty(CODE_PROPERTY, reason);
        return body;
    }

    /**
     * Handles a request body that failed the Bean Validation declared with
     * {@code @Valid}, reporting every field violation both joined in the detail
     * and as a structured {@code errors} list.
     *
     * @param exception body validation exception
     * @param request current request, for instance and request id
     * @return 400 problem with one entry per offending field
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ProblemDetail handleMethodArgumentNotValidException(MethodArgumentNotValidException exception,
            HttpServletRequest request) {
        List<ObjectError> errors = exception.getBindingResult().getAllErrors().stream()
                .sorted(Comparator.comparing(ValidationErrors::nameOf))
                .collect(Collectors.toList());
        ProblemDetail body = ProblemResponses.badRequest(ValidationErrors.joinedErrors(errors), request);
        body.setProperty(ERRORS_PROPERTY, ValidationErrors.fieldErrors(errors));
        return body;
    }

    /**
     * Handles a validation a service ran on the payload, such as a value that
     * must exist in system_parameter, with the same {@code errors} entries a
     * Bean Validation failure answers with.
     *
     * @param exception service validation failure carrying its field errors
     * @param request current request, for instance and request id
     * @return 400 problem with one entry per offending field
     */
    @ExceptionHandler(FieldValidationException.class)
    public ProblemDetail handleFieldValidation(FieldValidationException exception, HttpServletRequest request) {
        ProblemDetail body = ProblemResponses.badRequest(exception.getReason(), request);
        body.setProperty(ERRORS_PROPERTY, exception.getErrors());
        return body;
    }

    /**
     * Handles bodies that cannot be deserialized, such as malformed JSON, an
     * unknown enum literal or a value that is not a valid UUID.
     *
     * @param exception unreadable body exception
     * @param request current request, for instance and request id
     * @return 400 problem without leaking parser internals
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ProblemDetail handleHttpMessageNotReadableException(HttpMessageNotReadableException exception,
            HttpServletRequest request) {
        if (exception.getCause() instanceof InvalidFormatException invalid
                && invalid.getTargetType().isEnum()
                && StrictSectionSettingsPayloadHandler.isStrict(invalid.getTargetType().getEnclosingClass())) {
            return ProblemResponses.badRequest("Invalid section settings enum; expected one of "
                    + java.util.Arrays.toString(invalid.getTargetType().getEnumConstants()), request);
        }
        if (exception.getCause() instanceof PropertyBindingException binding
                && StrictSectionSettingsPayloadHandler.isStrict(binding.getReferringClass())) {
            return ProblemResponses.badRequest("Unsupported section settings property '"
                    + binding.getPropertyName()
                    + "'; only documented editorial fields are accepted", request);
        }
        return ProblemResponses.badRequest(UNREADABLE_BODY, request);
    }

    /**
     * Handles a required query parameter that the request omitted.
     *
     * @param exception missing parameter exception
     * @param request current request, for instance and request id
     * @return 400 problem naming the missing parameter
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ProblemDetail handleMissingServletRequestParameterException(
            MissingServletRequestParameterException exception, HttpServletRequest request) {
        return ProblemResponses.badRequest("Missing required parameter: "
                + exception.getParameterName(), request);
    }

    /**
     * Handles a required header that the request omitted, such as the
     * {@code X-User-Id} injected by the API Gateway.
     *
     * @param exception missing header exception
     * @param request current request, for instance and request id
     * @return 400 problem naming the missing header
     */
    @ExceptionHandler(MissingRequestHeaderException.class)
    public ProblemDetail handleMissingRequestHeaderException(MissingRequestHeaderException exception,
            HttpServletRequest request) {
        return ProblemResponses.badRequest("Missing required header: "
                + exception.getHeaderName(), request);
    }

    /**
     * Handles method argument type mismatch errors, reporting the type the
     * endpoint expected so the caller knows what to send.
     *
     * @param exception type mismatch exception
     * @param request current request, for instance and request id
     * @return 400 problem naming the parameter and the expected type
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ProblemDetail handleMethodArgumentTypeMismatchException(
            MethodArgumentTypeMismatchException exception, HttpServletRequest request) {
        return ProblemResponses.badRequest("Invalid value for " + exception.getName() + ": "
                + ProblemResponses.expectedTypeOf(exception) + " expected", request);
    }

    /**
     * Handles the request parameters that fall outside the range declared in
     * the specification, such as a page size of zero.
     *
     * @param exception constraint violation exception
     * @param request current request, for instance and request id
     * @return 400 problem with one entry per offending parameter
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ProblemDetail handleConstraintViolationException(ConstraintViolationException exception,
            HttpServletRequest request) {
        List<ConstraintViolation<?>> violations = exception.getConstraintViolations().stream()
                .sorted(Comparator.comparing(violation -> violation.getPropertyPath().toString()))
                .collect(Collectors.toList());
        ProblemDetail body = ProblemResponses.badRequest(ValidationErrors.joinedViolations(violations), request);
        body.setProperty(ERRORS_PROPERTY, ValidationErrors.violationFieldErrors(violations));
        return body;
    }

    /**
     * Handles a path that matches no endpoint, whether the dispatcher reports it
     * as a missing handler or as a missing static resource.
     *
     * @param exception routing exception
     * @param request current request, for instance and request id
     * @return 404 problem with the route-not-found type
     */
    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ProblemDetail handleUnmappedRoute(ServletException exception, HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.NOT_FOUND, ErrorTypes.ROUTE_NOT_FOUND,
                CourseErrorCodeDto.ROUTE_NOT_FOUND.getValue(), Map.of(), UNKNOWN_ROUTE, request);
    }

    /**
     * Handles a verb the route does not support.
     *
     * @param exception method-not-supported exception
     * @param request current request, for instance and request id
     * @return 405 problem with the method-not-allowed type
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ProblemDetail handleMethodNotSupported(HttpRequestMethodNotSupportedException exception,
            HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.METHOD_NOT_ALLOWED, ErrorTypes.METHOD_NOT_ALLOWED,
                "Method " + exception.getMethod() + " is not supported on that route", request);
    }

    /**
     * Handles a request whose {@code Content-Type} the endpoint does not accept.
     *
     * @param exception unsupported media type exception
     * @param request current request, for instance and request id
     * @return 415 problem with the unsupported-media-type type
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ProblemDetail handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException exception,
            HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                ErrorTypes.UNSUPPORTED_MEDIA_TYPE, "The request Content-Type is not supported", request);
    }

    /**
     * Handles a method-security denial raised while the request was dispatched,
     * so it answers the same problem the security chain answers outside it.
     *
     * @param exception denied authorization
     * @param request current request, for instance and request id
     * @return 403 problem with the access-denied type
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ProblemDetail handleAccessDenied(AccessDeniedException exception, HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                CourseErrorCodeDto.FORBIDDEN.getValue(), Map.of(), ACCESS_DENIED, request);
    }

    /**
     * Handles a request that reached the dispatcher without a valid identity.
     *
     * @param exception failed authentication
     * @param request current request, for instance and request id
     * @return 401 problem with the not-authenticated type
     */
    @ExceptionHandler(AuthenticationException.class)
    public ProblemDetail handleAuthentication(AuthenticationException exception, HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.UNAUTHORIZED, ErrorTypes.NOT_AUTHENTICATED,
                NOT_AUTHENTICATED, request);
    }

    /**
     * Handles a path variable that the mapping failed to supply. Reaching this
     * handler means the endpoint declaration and its mapping disagree, so the
     * failure belongs to the service rather than to the caller.
     *
     * @param exception missing path variable exception
     * @param request current request, for instance and request id
     * @return 500 problem without leaking the mapping detail
     */
    @ExceptionHandler(MissingPathVariableException.class)
    public ProblemDetail handleMissingPathVariableException(MissingPathVariableException exception,
            HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.INTERNAL_SERVER_ERROR, ErrorTypes.UNEXPECTED_ERROR,
                MISSING_PATH_VARIABLE, request);
    }

    /**
     * Handles a write a database constraint refused. A unique index refusing it means two
     * concurrent requests both passed the service check (two enrollment requests of the same
     * student, for example): the caller may retry after reloading, so it is a 409. Any other
     * constraint (not null, foreign key, check) is a bug of the service and stays a 500. Only the
     * constraint name is logged: the database message may carry the values of the row.
     *
     * @param exception constraint violation reported by the database
     * @param request current request, for instance and request id
     * @return 409 problem for a unique index, 500 problem otherwise
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ProblemDetail handleDataIntegrityViolation(DataIntegrityViolationException exception,
            HttpServletRequest request) {
        // Hibernate's exception, not the jakarta.validation one imported above.
        org.hibernate.exception.ConstraintViolationException constraint = hibernateViolationOf(exception);
        String constraintName = constraint == null ? null : constraint.getConstraintName();
        if (isUniqueViolation(exception, constraint)) {
            LOG.warn("Unique constraint {} refused {} {}", constraintName, request.getMethod(),
                    request.getRequestURI());
            return ProblemResponses.problem(HttpStatus.CONFLICT, ErrorTypes.CONFLICT,
                    ErrorTypes.codeFor(HttpStatus.CONFLICT), Map.of(), RESOURCE_CONFLICT, request);
        }
        LOG.error("Constraint {} ({}) refused {} {}", constraintName,
                constraint == null ? null : constraint.getKind(), request.getMethod(), request.getRequestURI());
        return ProblemResponses.problem(HttpStatus.INTERNAL_SERVER_ERROR, ErrorTypes.UNEXPECTED_ERROR,
                UNEXPECTED_ERROR, request);
    }

    private static org.hibernate.exception.ConstraintViolationException hibernateViolationOf(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException violation) {
                return violation;
            }
        }
        return null;
    }

    private static boolean isUniqueViolation(Throwable exception,
            org.hibernate.exception.ConstraintViolationException constraint) {
        if (constraint != null && constraint.getKind()
                == org.hibernate.exception.ConstraintViolationException.ConstraintKind.UNIQUE) {
            return true;
        }
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && UNIQUE_VIOLATION_STATE.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Handles an upload larger than the multipart limit.
     *
     * @param exception size limit exception raised while reading the request
     * @param request current request, for instance and request id
     * @return 413 problem
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ProblemDetail handleMaxUploadSize(MaxUploadSizeExceededException exception,
            HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.PAYLOAD_TOO_LARGE, ErrorTypes.typeFor(HttpStatus.PAYLOAD_TOO_LARGE),
                ErrorTypes.codeFor(HttpStatus.PAYLOAD_TOO_LARGE), Map.of(), "The uploaded file is too large", request);
    }

    /**
     * Handles a multipart request without the expected part.
     *
     * @param exception missing part
     * @param request current request, for instance and request id
     * @return 400 problem with the validation type
     */
    @ExceptionHandler(MissingServletRequestPartException.class)
    public ProblemDetail handleMissingPart(MissingServletRequestPartException exception, HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION,
                ErrorTypes.codeFor(HttpStatus.BAD_REQUEST), Map.of(),
                "Missing required part: " + exception.getRequestPartName(), request);
    }

    /**
     * Handles a multipart body that could not be parsed.
     *
     * @param exception malformed multipart body
     * @param request current request, for instance and request id
     * @return 400 problem with the validation type
     */
    @ExceptionHandler(MultipartException.class)
    public ProblemDetail handleMalformedMultipart(MultipartException exception, HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION,
                ErrorTypes.codeFor(HttpStatus.BAD_REQUEST), Map.of(),
                "The multipart request could not be read", request);
    }

    /**
     * Handles an {@code Accept} header the endpoint cannot satisfy.
     *
     * @param exception not-acceptable exception
     * @param request current request, for instance and request id
     * @return 406 problem
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ProblemDetail handleNotAcceptable(HttpMediaTypeNotAcceptableException exception,
            HttpServletRequest request) {
        return ProblemResponses.problem(HttpStatus.NOT_ACCEPTABLE, ErrorTypes.typeFor(HttpStatus.NOT_ACCEPTABLE),
                ErrorTypes.codeFor(HttpStatus.NOT_ACCEPTABLE), Map.of(),
                "The requested representation is not available", request);
    }

    /**
     * Handles a parameter refused by a validation annotation on the controller method
     * (for example a {@code @Max} on a page size).
     *
     * Answers the same {@code errors} list as {@link #handleConstraintViolationException}, so the
     * client knows which parameter was refused.
     *
     * @param exception method validation failure
     * @param request current request, for instance and request id
     * @return 400 problem with one entry per offending parameter
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ProblemDetail handleMethodValidation(HandlerMethodValidationException exception,
            HttpServletRequest request) {
        List<ConstraintViolation<?>> violations = violationsOf(exception);
        violations.sort(Comparator.comparing(violation -> violation.getPropertyPath().toString()));
        ProblemDetail body = ProblemResponses.badRequest(ValidationErrors.joinedViolations(violations), request);
        body.setProperty(ERRORS_PROPERTY, ValidationErrors.violationFieldErrors(violations));
        return body;
    }

    private static List<ConstraintViolation<?>> violationsOf(HandlerMethodValidationException exception) {
        List<ConstraintViolation<?>> violations = new ArrayList<>();
        for (ParameterValidationResult result : exception.getParameterValidationResults()) {
            result.getResolvableErrors().forEach(error -> {
                try {
                    violations.add(result.unwrap(error, ConstraintViolation.class));
                } catch (IllegalArgumentException notAViolation) {
                    // A Spring-only error carries no constraint: it is left to the generic detail.
                    LOG.debug("Method validation error without a constraint: {}", error.getDefaultMessage());
                }
            });
        }
        return violations;
    }

    /**
     * Last resort: any exception no other handler claims becomes a 500 problem
     * instead of the default Spring Boot error body that does not match the
     * contract. The exception is logged, never returned.
     *
     * @param exception the unhandled failure
     * @param request current request, for instance and request id
     * @return 500 problem with the unexpected-error type
     */
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleUnexpectedException(Exception exception, HttpServletRequest request) {
        LOG.error("Unhandled exception while processing {} {}",
                request.getMethod(), request.getRequestURI(), exception);
        return ProblemResponses.problem(HttpStatus.INTERNAL_SERVER_ERROR, ErrorTypes.UNEXPECTED_ERROR,
                UNEXPECTED_ERROR, request);
    }
}
