package com.utn.socialnotifications.common.web;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationError;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * Last-resort error advice of the service: every error that no feature advice handles leaves here as
 * problem+json in the common contract shape ({@code code}, {@code params}, {@code errors},
 * {@code timestamp}).
 *
 * <p>It extends {@link ResponseEntityExceptionHandler} so every Spring MVC failure (405, 406, 415,
 * missing parameter or header, type mismatch, unreadable body, method validation, unknown route...)
 * goes through {@link #handleExceptionInternal}. It runs with the lowest precedence: feature advices
 * (chat, appeals, directory) carry an explicit higher {@link Order}, so its catch-all never shadows them.
 */
@RestControllerAdvice
@Order(AdviceOrder.GLOBAL)
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String INVALID_REQUEST = "Invalid request";

    /** Clock shared with the authorization error responder. */
    private final Clock clock;

    /** Creates a handler with the system clock for standalone MVC tests. */
    public GlobalExceptionHandler() {
        this(Clock.systemUTC());
    }

    /**
     * Creates a handler with the application clock.
     *
     * @param problemClock timestamp source shared with the authz error responder.
     */
    @Autowired
    public GlobalExceptionHandler(final Clock problemClock) {
        this.clock = problemClock;
    }

    /**
     * Business errors of the notifications side.
     *
     * @param exception business error.
     * @param request current request.
     * @return the problem.
     */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> api(final ApiException exception, final HttpServletRequest request) {
        if (exception.getCode() == NotificationsErrorCode.ROUTE_NOT_FOUND) {
            return ResponseEntity.status(exception.getStatus()).body(Problems.resourceNotFound(request, clock));
        }
        return ResponseEntity.status(exception.getStatus()).body(Problems.of(exception.getStatus(), exception.getCode())
                .type(exception.getType())
                .title(exception.getTitle())
                .detail(exception.getMessage())
                .params(exception.getParams())
                .errors(exception.getErrors())
                .build(request));
    }

    /**
     * Starter resource misses use the same hidden-resource problem as ordinary missing rows.
     *
     * @param exception hidden resource signal.
     * @param request current request.
     * @return generic resource 404.
     */
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ProblemDetail> hiddenResource(final ResourceNotFoundException exception,
                                                        final HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Problems.resourceNotFound(request, clock));
    }

    /**
     * Template syntax errors, one {@code {field, code, params}} entry per problem. Each entry also
     * keeps the legacy {@code position} and {@code message} the template editor reads today.
     *
     * @param exception validation failure.
     * @param request current request.
     * @return the problem.
     */
    @ExceptionHandler(TemplateValidationException.class)
    public ProblemDetail templateValidation(final TemplateValidationException exception,
                                            final HttpServletRequest request) {
        return Problems.of(NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_INVALID)
                .type(ErrorTypes.TEMPLATE_VALIDATION)
                .title("Invalid template")
                .detail(exception.getMessage())
                .errors(describe(exception.getResult().errors()))
                .build(request);
    }

    /**
     * Method security denials raised inside a controller. Without this the catch-all would turn them
     * into 500; the status follows the same rule as the Spring Security handlers.
     *
     * @param exception denial.
     * @param request current request.
     * @return 401 for an anonymous caller, 403 otherwise.
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    public ResponseEntity<ProblemDetail> denied(final RuntimeException exception, final HttpServletRequest request) {
        ProblemDetail problem = SecurityProblems.problem(
                exception instanceof AuthenticationException || isAnonymous(), request);
        return ResponseEntity.status(problem.getStatus()).body(problem);
    }

    /**
     * Constraint violations that no feature advice translated into a business code.
     *
     * @param exception integrity failure.
     * @param request current request.
     * @return 409 without database details.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ProblemDetail> integrity(final DataIntegrityViolationException exception,
                                                   final HttpServletRequest request) {
        LOG.warn("Unmapped data integrity violation on {}", request.getRequestURI(), exception);
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Problems.of(NotificationsErrorCode.CONFLICT)
                .detail("The change conflicts with the stored data.")
                .build(request));
    }

    /**
     * Catch-all for anything unexpected. The response never carries the exception message, class
     * name or stack trace; those go to the log only.
     *
     * @param exception unexpected failure.
     * @param request current request.
     * @param response current response.
     * @return 500 INTERNAL_ERROR, or the status of an {@link ResponseStatus}-annotated exception.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> unexpected(final Exception exception, final HttpServletRequest request,
                                                    final HttpServletResponse response) {
        if (response != null && response.isCommitted()) {
            LOG.debug("Error after the response was committed on {}", request.getRequestURI(), exception);
            return null;
        }
        Optional<HttpStatus> declared = declaredStatus(exception);
        if (declared.isPresent()) {
            HttpStatus status = declared.get();
            return ResponseEntity.status(status).body(Problems.of(status, codeFor(status)).build(request));
        }
        LOG.error("Unexpected error on {} {}", request.getMethod(), request.getRequestURI(), exception);
        return ResponseEntity.internalServerError().body(Problems.of(NotificationsErrorCode.INTERNAL_ERROR)
                .detail("An unexpected error occurred.")
                .build(request));
    }

    /**
     * Single exit for every Spring MVC failure handled by the base class.
     *
     * @param exception framework failure.
     * @param body body proposed by the base class, ignored.
     * @param headers headers proposed by the base class, kept (Allow, Accept...).
     * @param statusCode status chosen by the base class.
     * @param request current request.
     * @return the problem in the contract shape.
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(final Exception exception, final Object body,
                                                             final HttpHeaders headers,
                                                             final HttpStatusCode statusCode,
                                                             final WebRequest request) {
        HttpServletRequest servletRequest = request instanceof ServletWebRequest servlet ? servlet.getRequest() : null;
        if (statusCode.is5xxServerError() && !(exception instanceof AsyncRequestTimeoutException)) {
            LOG.error("Framework error on {}", servletRequest == null ? "?" : servletRequest.getRequestURI(),
                    exception);
        }
        ProblemDetail problem = frameworkProblem(exception, statusCode).build(servletRequest);
        return ResponseEntity.status(statusCode).headers(headers).body(problem);
    }

    private Problems frameworkProblem(final Exception exception, final HttpStatusCode statusCode) {
        if (exception instanceof MethodArgumentNotValidException invalid) {
            return validation("The request has invalid fields.",
                    FieldErrors.from(invalid.getBindingResult().getFieldErrors(), isJsonBody(invalid.getParameter())));
        }
        if (exception instanceof HandlerMethodValidationException invalid) {
            return validation("The request has invalid parameters.", parameterErrors(invalid));
        }
        if (exception instanceof MissingServletRequestParameterException missing) {
            return validation("Required parameter '" + missing.getParameterName() + "' is missing.",
                    List.of(FieldErrors.entry(missing.getParameterName(), NotificationsErrorCode.VALIDATION_REQUIRED)));
        }
        if (exception instanceof MissingRequestHeaderException missing) {
            return validation("Required header '" + missing.getHeaderName() + "' is missing.",
                    List.of(FieldErrors.entry(missing.getHeaderName(), NotificationsErrorCode.VALIDATION_REQUIRED)));
        }
        if (exception instanceof TypeMismatchException mismatch) {
            String name = mismatch.getPropertyName() == null ? "parameter" : mismatch.getPropertyName();
            return validation("Parameter '" + name + "' does not have the expected format.",
                    List.of(FieldErrors.entry(name, NotificationsErrorCode.VALIDATION_INVALID_FORMAT)));
        }
        if (exception instanceof HttpMessageNotReadableException) {
            return validation("The request body is not valid JSON.", List.of());
        }
        if (exception instanceof HttpRequestMethodNotSupportedException unsupported) {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("method", unsupported.getMethod());
            if (unsupported.getSupportedMethods() != null) {
                params.put("allowed", List.of(unsupported.getSupportedMethods()));
            }
            return Problems.of(statusCode, NotificationsErrorCode.METHOD_NOT_ALLOWED)
                    .type(ErrorTypes.ROUTE_NOT_FOUND)
                    .title("Method not supported")
                    .detail("Method " + unsupported.getMethod() + " is not supported on that route.")
                    .params(params);
        }
        if (exception instanceof NoResourceFoundException || exception instanceof NoHandlerFoundException) {
            return Problems.of(statusCode, NotificationsErrorCode.ROUTE_NOT_FOUND)
                    .type(ErrorTypes.ROUTE_NOT_FOUND)
                    .title("Route not found")
                    .detail("The requested route does not exist.");
        }
        if (exception instanceof HttpMediaTypeNotSupportedException) {
            return Problems.of(statusCode, NotificationsErrorCode.UNSUPPORTED_MEDIA_TYPE)
                    .detail("The Content-Type of the request is not supported.");
        }
        if (exception instanceof HttpMediaTypeNotAcceptableException) {
            return Problems.of(statusCode, NotificationsErrorCode.NOT_ACCEPTABLE)
                    .detail("The requested response media type is not available.");
        }
        if (exception instanceof MaxUploadSizeExceededException) {
            return Problems.of(statusCode, NotificationsErrorCode.PAYLOAD_TOO_LARGE)
                    .detail("The request is too large.");
        }
        if (exception instanceof AsyncRequestTimeoutException) {
            return Problems.of(statusCode, NotificationsErrorCode.TIMEOUT)
                    .detail("The request timed out.");
        }
        NotificationsErrorCode code = codeFor(statusCode);
        return Problems.of(statusCode, code).detail(code == NotificationsErrorCode.INTERNAL_ERROR
                ? "An unexpected error occurred." : null);
    }

    private static Problems validation(final String detail, final List<Map<String, Object>> errors) {
        return Problems.of(NotificationsErrorCode.VALIDATION_ERROR)
                .type(ErrorTypes.VALIDATION)
                .title(INVALID_REQUEST)
                .detail(detail)
                .errors(errors);
    }

    private static List<Map<String, Object>> parameterErrors(final HandlerMethodValidationException exception) {
        return exception.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream().map(error -> FieldErrors.entry(
                        parameterName(result.getMethodParameter()),
                        FieldErrors.codeOf(error.getCodes() == null || error.getCodes().length == 0
                                ? null : lastSegment(error.getCodes()[error.getCodes().length - 1])))))
                .toList();
    }

    private static String parameterName(final MethodParameter parameter) {
        org.springframework.web.bind.annotation.RequestParam param =
                parameter.getParameterAnnotation(org.springframework.web.bind.annotation.RequestParam.class);
        if (param != null && !param.name().isBlank()) {
            return param.name();
        }
        org.springframework.web.bind.annotation.RequestHeader header =
                parameter.getParameterAnnotation(org.springframework.web.bind.annotation.RequestHeader.class);
        if (header != null && !header.name().isBlank()) {
            return header.name();
        }
        org.springframework.web.bind.annotation.PathVariable path =
                parameter.getParameterAnnotation(org.springframework.web.bind.annotation.PathVariable.class);
        if (path != null && !path.name().isBlank()) {
            return path.name();
        }
        String name = parameter.getParameterName();
        return name == null ? "parameter" : name;
    }

    private static String lastSegment(final String code) {
        int dot = code.lastIndexOf('.');
        return dot < 0 ? code : code.substring(dot + 1);
    }

    private static boolean isJsonBody(final MethodParameter parameter) {
        return parameter != null && parameter.hasParameterAnnotation(RequestBody.class);
    }

    private static NotificationsErrorCode codeFor(final HttpStatusCode status) {
        return switch (status.value()) {
            case 401 -> NotificationsErrorCode.UNAUTHENTICATED;
            case 403 -> NotificationsErrorCode.FORBIDDEN;
            case 404 -> NotificationsErrorCode.NOT_FOUND;
            case 405 -> NotificationsErrorCode.METHOD_NOT_ALLOWED;
            case 406 -> NotificationsErrorCode.NOT_ACCEPTABLE;
            case 409 -> NotificationsErrorCode.CONFLICT;
            case 413 -> NotificationsErrorCode.PAYLOAD_TOO_LARGE;
            case 415 -> NotificationsErrorCode.UNSUPPORTED_MEDIA_TYPE;
            default -> status.is4xxClientError() ? NotificationsErrorCode.BAD_REQUEST
                    : NotificationsErrorCode.INTERNAL_ERROR;
        };
    }

    private static Optional<HttpStatus> declaredStatus(final Exception exception) {
        ResponseStatus annotation = AnnotatedElementUtils.findMergedAnnotation(exception.getClass(),
                ResponseStatus.class);
        return annotation == null ? Optional.empty() : Optional.of(annotation.code());
    }

    private static boolean isAnonymous() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken;
    }

    private static List<Map<String, Object>> describe(final List<TemplateValidationError> errors) {
        return errors.stream()
                .map(error -> {
                    Map<String, Object> entry = FieldErrors.entry(templateField(error.field()),
                            templateCode(error.code()), Map.of("position", error.position()));
                    entry.put("position", error.position());
                    entry.put("message", error.message());
                    return entry;
                })
                .toList();
    }

    private static String templateField(final String field) {
        return switch (field) {
            case TemplateValidationError.FIELD_TITLE -> "title_template";
            case TemplateValidationError.FIELD_BODY -> "body_template";
            case TemplateValidationError.FIELD_VARIABLE -> "required_variables";
            default -> field;
        };
    }

    private static NotificationsErrorCode templateCode(final String code) {
        try {
            return NotificationsErrorCode.valueOf("NOTIFICATIONS_TEMPLATE_" + code);
        } catch (IllegalArgumentException unknown) {
            return NotificationsErrorCode.NOTIFICATIONS_TEMPLATE_INVALID;
        }
    }
}
