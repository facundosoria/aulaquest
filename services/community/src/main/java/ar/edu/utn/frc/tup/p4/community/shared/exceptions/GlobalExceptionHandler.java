package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import jakarta.persistence.PersistenceException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.sql.SQLTransientConnectionException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.TransactionException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every failure into one RFC 9457 {@code application/problem+json}
 * document (including Spring MVC's own errors, via the base class).
 * Internal messages are never exposed. {@code instance} is the request path
 * only, on purpose: query strings may carry sensitive data.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    /** MDC key of the correlation id, set by the request log filter. */
    private static final String MDC_REQUEST_ID = "requestId";

    /** Name of the extra member with the correlation id. */
    private static final String REQUEST_ID_PROPERTY = "requestId";

    /** Name of the extra member with the validation errors. */
    private static final String ERRORS_PROPERTY = "errors";

    /** Name of the extra member with the stable code the front translates by. */
    private static final String CODE_PROPERTY = "code";

    /** Name of the extra member with the values the translated message interpolates. */
    private static final String PARAMS_PROPERTY = "params";

    /** Name of the extra member with the instant of the failure (ISO-8601, UTC). */
    private static final String TIMESTAMP_PROPERTY = "timestamp";

    /** Generic detail of unexpected failures. */
    private static final String UNEXPECTED_DETAIL = "Unexpected error";

    /** Generic detail of unmapped routes (the framework's own detail is not exposed). */
    private static final String NOT_FOUND_DETAIL = "Resource not found";

    /** Fallback detail of framework client errors without a body. */
    private static final String BAD_REQUEST_DETAIL = "The request is not valid";

    /** Seconds a client is told to wait when the connection pool is exhausted. */
    private static final int POOL_RETRY_AFTER_SECONDS = 5;

    /** Deepest cause inspected, so a cyclic chain can never loop forever. */
    private static final int MAX_CAUSE_DEPTH = 16;

    /** Detail of the 503 answered when no database connection could be obtained. */
    private static final String POOL_EXHAUSTED_DETAIL = "The service is busy, try again later";

    /** Name of the dependency reported when the database connection pool is exhausted. */
    private static final String DATABASE_DEPENDENCY = "database";

    /** Property boundaries for the service's snake_case JSON field contract. */
    private static final Pattern CAMEL_BOUNDARY = Pattern.compile("([a-z0-9])([A-Z])");

    /** Logger of this handler. */
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Package-private: instantiated by Spring (and tests in this package). */
    GlobalExceptionHandler() {
        super();
    }

    /**
     * Handles the business errors of this service.
     *
     * @param ex  the business error
     * @param req the current request
     * @return the problem response
     */
    @ExceptionHandler(CommunityException.class)
    public ResponseEntity<Object> handleCommunity(final CommunityException ex,
            final HttpServletRequest req) {
        // Same detail on every 404: the text cannot tell
        // an existing id from a missing one.
        final String detail = ex.getStatus() == HttpStatus.NOT_FOUND ? NOT_FOUND_DETAIL : ex.getMessage();
        final ProblemDetail problem = problem(ex.getType(), ex.getCode(), ex.getStatus(), detail,
                ex.getParams(), req);
        if (ex.getStatus().is5xxServerError()) {
            LOG.warn("Business error {} on {} {} (type={}, requestId={})", ex.getStatus().value(),
                    req.getMethod(), req.getRequestURI(), ex.getType(), requestId(req));
        } else {
            LOG.debug("Business error {} on {} {} (type={}, requestId={})", ex.getStatus().value(),
                    req.getMethod(), req.getRequestURI(), ex.getType(), requestId(req));
        }
        final HttpHeaders headers = new HttpHeaders();
        if (ex.getStatus() == HttpStatus.SERVICE_UNAVAILABLE && ex.getRetryAfterSeconds() != null) {
            headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()));
        }
        return respond(problem, headers);
    }

    /**
     * Builds the 422 problem with the field errors of a {@code @Valid} body.
     * Field paths use snake_case by convention; {@code @JsonProperty} is not read.
     * Indexed paths such as {@code tags[0]} retain their indices.
     * {@inheritDoc}
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(final MethodArgumentNotValidException ex,
            final HttpHeaders headers, final HttpStatusCode status, final WebRequest request) {
        final List<Map<String, Object>> errors = new ArrayList<>();
        for (final ObjectError error : ex.getBindingResult().getAllErrors()) {
            final String field = error instanceof FieldError fieldError ? fieldError.getField()
                    : error.getObjectName();
            errors.add(FieldErrors.of(jsonField(field), error));
        }
        return validationProblem(errors, servletRequest(request));
    }

    /**
     * Builds the 422 problem with the errors of validated method parameters.
     * {@inheritDoc}
     */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            final HandlerMethodValidationException ex, final HttpHeaders headers, final HttpStatusCode status,
            final WebRequest request) {
        final List<Map<String, Object>> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            final String parameter = String.valueOf(result.getMethodParameter().getParameterName());
            for (final MessageSourceResolvable error : result.getResolvableErrors()) {
                final String field = error instanceof FieldError fieldError ? fieldError.getField() : parameter;
                errors.add(FieldErrors.of(field, error, result.getArgument()));
            }
        });
        return validationProblem(errors, servletRequest(request));
    }

    /**
     * Rebuilds every framework body as the service's problem document, keeping
     * the framework headers (for example {@code Allow} or {@code Accept}).
     * {@inheritDoc}
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(final Exception ex, final Object body,
            final HttpHeaders headers, final HttpStatusCode statusCode, final WebRequest request) {
        final HttpServletRequest req = servletRequest(request);
        final HttpStatus status = HttpStatus.valueOf(statusCode.value());
        final String detail;
        if (status.is5xxServerError()) {
            LOG.error("Framework error on {} {} (requestId={})", req.getMethod(), req.getRequestURI(),
                    requestId(req), ex);
            detail = UNEXPECTED_DETAIL;
        } else {
            LOG.debug("Client error {} on {} {} (requestId={}): {}", status.value(), req.getMethod(),
                    req.getRequestURI(), requestId(req), ex.getMessage());
            detail = status == HttpStatus.NOT_FOUND ? NOT_FOUND_DETAIL : detailOf(body);
        }
        final HttpHeaders out = new HttpHeaders();
        if (headers != null) {
            out.putAll(headers);
        }
        return respond(problem(ProblemCodes.slugOf(status), ProblemCodes.codeOf(status), status, detail, Map.of(), req), out);
    }

    /**
     * Handles Spring Security authorization failures (including method security).
     *
     * @param ex  the denial
     * @param req the current request
     * @return a 403 problem
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> handleAccessDenied(final AccessDeniedException ex,
            final HttpServletRequest req) {
        final Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        LOG.debug("Access denied on {} {} for {} (requestId={})", req.getMethod(), req.getRequestURI(),
                auth == null ? "anonymous" : auth.getName(), requestId(req));
        return respond(problem(ErrorTypes.ACCESS_DENIED, ErrorCode.FORBIDDEN, HttpStatus.FORBIDDEN,
                "You are not allowed to perform this action", Map.of(), req), new HttpHeaders());
    }

    /**
     * Answers 503 with {@code Retry-After} when the connection pool is exhausted.
     *
     * @param ex  the persistence failure
     * @param req the current request
     * @return a 503 problem for pool exhaustion, otherwise the 500 problem
     */
    @ExceptionHandler({DataAccessException.class, TransactionException.class, PersistenceException.class})
    public ResponseEntity<Object> handlePersistenceFailure(final Exception ex, final HttpServletRequest req) {
        if (!isPoolExhausted(ex)) {
            return handleUnexpected(ex, req);
        }
        LOG.warn("Connection pool exhausted on {} {} (requestId={}): {}", req.getMethod(), req.getRequestURI(),
                requestId(req), ex.getClass().getSimpleName());
        final HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, String.valueOf(POOL_RETRY_AFTER_SECONDS));
        return respond(problem(ErrorTypes.SERVICE_UNAVAILABLE, ErrorCode.SERVICE_UNAVAILABLE,
                HttpStatus.SERVICE_UNAVAILABLE, POOL_EXHAUSTED_DETAIL, Map.of("dependency", DATABASE_DEPENDENCY),
                req), headers);
    }

    /**
     * Last resort for anything unexpected. The real cause is only logged.
     *
     * @param ex  the unexpected failure
     * @param req the current request
     * @return a 500 problem with a generic detail
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(final Exception ex, final HttpServletRequest req) {
        LOG.error("Unexpected error on {} {} (requestId={})", req.getMethod(), req.getRequestURI(),
                requestId(req), ex);
        return respond(problem(ErrorTypes.INTERNAL_ERROR, ErrorCode.INTERNAL_ERROR,
                HttpStatus.INTERNAL_SERVER_ERROR, UNEXPECTED_DETAIL, Map.of(), req), new HttpHeaders());
    }

    private static boolean isPoolExhausted(final Throwable failure) {
        Throwable cause = failure;
        int depth = 0;
        while (cause != null && depth < MAX_CAUSE_DEPTH) {
            if (cause instanceof SQLTransientConnectionException) {
                return true;
            }
            cause = cause.getCause();
            depth++;
        }
        return false;
    }

    private static ResponseEntity<Object> validationProblem(final List<Map<String, Object>> errors,
            final HttpServletRequest req) {
        final ProblemDetail problem = problem(ErrorTypes.VALIDATION_FAILED, ErrorCode.VALIDATION_ERROR,
                HttpStatus.UNPROCESSABLE_CONTENT, "The request is not valid", Map.of(), req);
        problem.setProperty(ERRORS_PROPERTY, errors);
        return respond(problem, new HttpHeaders());
    }

    private static ResponseEntity<Object> respond(final ProblemDetail problem, final HttpHeaders headers) {
        return ResponseEntity.status(problem.getStatus())
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static ProblemDetail problem(final String slug, final ErrorCode code, final HttpStatus status,
            final String detail, final Map<String, Object> params, final HttpServletRequest req) {
        final ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(ErrorTypes.uri(slug)));
        problem.setTitle(titleOf(slug));
        problem.setInstance(URI.create(req.getRequestURI()));
        problem.setProperty(CODE_PROPERTY, code.name());
        problem.setProperty(PARAMS_PROPERTY, params);
        problem.setProperty(ERRORS_PROPERTY, List.of());
        problem.setProperty(TIMESTAMP_PROPERTY, Instant.now().toString());
        final String requestId = requestId(req);
        if (requestId != null) {
            problem.setProperty(REQUEST_ID_PROPERTY, requestId);
        }
        return problem;
    }

    private static HttpServletRequest servletRequest(final WebRequest request) {
        return ((ServletWebRequest) request).getRequest();
    }

    private static String detailOf(final Object body) {
        if (body instanceof ProblemDetail problemDetail && problemDetail.getDetail() != null) {
            return problemDetail.getDetail();
        }
        return BAD_REQUEST_DETAIL;
    }

    private static String requestId(final HttpServletRequest req) {
        final String header = req.getHeader(IdentityHeaders.REQUEST_ID);
        if (header != null && !header.isBlank()) {
            return header;
        }
        final String mdc = MDC.get(MDC_REQUEST_ID);
        return mdc == null || mdc.isBlank() ? null : mdc;
    }

    private static String jsonField(final String field) {
        return CAMEL_BOUNDARY.matcher(field).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
    }

    private static String titleOf(final String slug) {
        final String spaced = slug.replace('-', ' ');
        return Character.toUpperCase(spaced.charAt(0)) + spaced.substring(1);
    }
}
