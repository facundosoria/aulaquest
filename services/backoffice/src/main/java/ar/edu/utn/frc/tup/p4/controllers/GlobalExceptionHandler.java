package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.exceptions.ParameterNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.common.exceptions.ValidationErrors;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.ErrorResponse;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Centralized exception handler conforming to RFC 9457 ProblemDetail contract.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** Logger instance. */
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** Clock used for timestamping error responses. */
    private final Clock clock;

    /**
     * Constructs the handler injecting the application clock.
     *
     * @param systemClock system UTC clock
     */
    public GlobalExceptionHandler(Clock systemClock) {
        this.clock = systemClock != null ? systemClock : Clock.systemUTC();
    }

    /**
     * Default constructor for production and test environments.
     */
    public GlobalExceptionHandler() {
        this(Clock.systemUTC());
    }

    /**
     * Handles validation errors from @Valid requests.
     *
     * @param ex MethodArgumentNotValidException
     * @return ResponseEntity with ProblemDetail and 400 status
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidationExceptions(MethodArgumentNotValidException ex) {
        String details = ex.getBindingResult().getAllErrors().stream()
                .map(error -> error instanceof FieldError fieldError
                        ? describeFieldError(fieldError)
                        : (error.getDefaultMessage() != null
                                ? error.getDefaultMessage() : "Request validation failed"))
                .collect(Collectors.joining("; "));
        String message = details.isBlank() ? "Request validation failed" : details;
        LOG.warn("Validation error: {}", message);
        Object target = ex.getBindingResult().getTarget();
        Class<?> targetType = target != null ? target.getClass() : null;
        List<Map<String, Object>> errors = ex.getBindingResult().getAllErrors().stream()
                .map(error -> error instanceof FieldError fieldError
                        ? ValidationErrors.fromFieldError(fieldError, targetType)
                        : ValidationErrors.item(null, BackofficeErrorCode.VALIDATION_INVALID_VALUE,
                                Collections.emptyMap()))
                .toList();
        return buildProblemResponse(HttpStatus.BAD_REQUEST, BackofficeErrorCode.VALIDATION_ERROR,
                Collections.emptyMap(), errors, message, null);
    }

    /**
     * Handles a missing or unconvertible header, parameter or request body.
     *
     * @param ex binding failure raised before the controller method runs
     * @return ResponseEntity with ProblemDetail and 400 status
     */
    @ExceptionHandler({MissingRequestHeaderException.class, MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<ProblemDetail> handleRequestBindingException(Exception ex) {
        String message = switch (ex) {
            case MissingRequestHeaderException header ->
                    "Missing required header " + header.getHeaderName();
            case MissingServletRequestParameterException parameter ->
                    "Missing required parameter " + parameter.getParameterName();
            case MethodArgumentTypeMismatchException mismatch ->
                    "Parameter " + mismatch.getName() + " has an invalid format";
            default -> "The request body is missing or malformed";
        };
        LOG.warn("Request binding error: {}", message);

        Map<String, Object> params = switch (ex) {
            case MissingRequestHeaderException header -> Map.of("header", header.getHeaderName());
            case MissingServletRequestParameterException parameter -> Map.of("parameter", parameter.getParameterName());
            case MethodArgumentTypeMismatchException mismatch -> Map.of("field", mismatch.getName());
            default -> Collections.emptyMap();
        };

        BackofficeErrorCode code = switch (ex) {
            case MissingRequestHeaderException ignored -> BackofficeErrorCode.VALIDATION_REQUIRED;
            case MissingServletRequestParameterException ignored -> BackofficeErrorCode.VALIDATION_REQUIRED;
            case MethodArgumentTypeMismatchException ignored -> BackofficeErrorCode.VALIDATION_INVALID_FORMAT;
            default -> BackofficeErrorCode.BAD_REQUEST;
        };

        return buildProblemResponse(HttpStatus.BAD_REQUEST, code, params, bindingErrors(ex), message, null);
    }

    /**
     * Builds the per-field entry of a header, parameter or type binding failure.
     *
     * @param ex binding failure raised before the controller method runs
     * @return one {@code {field, code, params}} item, or empty for a bad body
     */
    private static List<Map<String, Object>> bindingErrors(Exception ex) {
        Map<String, Object> item = switch (ex) {
            case MissingRequestHeaderException header -> ValidationErrors.item(header.getHeaderName(),
                    BackofficeErrorCode.VALIDATION_REQUIRED, Collections.emptyMap());
            case MissingServletRequestParameterException parameter -> ValidationErrors.item(
                    parameter.getParameterName(), BackofficeErrorCode.VALIDATION_REQUIRED, Collections.emptyMap());
            case MethodArgumentTypeMismatchException mismatch -> ValidationErrors.item(mismatch.getName(),
                    BackofficeErrorCode.VALIDATION_INVALID_FORMAT, Collections.emptyMap());
            default -> null;
        };
        return item != null ? List.of(item) : Collections.emptyList();
    }

    /**
     * Maps HTTP protocol errors (404, 405, 406 and 415) to ProblemDetail.
     *
     * @param ex protocol error raised by Spring MVC before any controller runs
     * @return ResponseEntity with ProblemDetail and appropriate headers
     */
    @ExceptionHandler({NoResourceFoundException.class, NoHandlerFoundException.class,
            HttpRequestMethodNotSupportedException.class, HttpMediaTypeNotSupportedException.class,
            HttpMediaTypeNotAcceptableException.class})
    public ResponseEntity<ProblemDetail> handleProtocolException(Exception ex) {
        HttpStatus status = HttpStatus.NOT_FOUND;
        HttpHeaders headers = HttpHeaders.EMPTY;
        if (ex instanceof ErrorResponse errorResponse) {
            HttpStatus resolved = HttpStatus.resolve(errorResponse.getStatusCode().value());
            status = resolved != null ? resolved : HttpStatus.BAD_REQUEST;
            headers = errorResponse.getHeaders();
        }

        BackofficeErrorCode code;
        Map<String, Object> params = Collections.emptyMap();
        String message = "Resource not found";

        if (ex instanceof HttpRequestMethodNotSupportedException method) {
            code = BackofficeErrorCode.METHOD_NOT_ALLOWED;
            message = "HTTP method " + method.getMethod() + " is not supported by this resource";
            params = Map.of("method", method.getMethod());
        } else if (ex instanceof HttpMediaTypeNotSupportedException) {
            code = BackofficeErrorCode.UNSUPPORTED_MEDIA_TYPE;
            message = "Content type is not supported";
        } else if (ex instanceof HttpMediaTypeNotAcceptableException) {
            code = BackofficeErrorCode.NOT_ACCEPTABLE;
            message = "Requested media type is not acceptable";
        } else {
            code = BackofficeErrorCode.ROUTE_NOT_FOUND;
        }

        LOG.warn("HTTP protocol error ({}): {}", status.value(), message);
        return buildProblemResponse(status, code, params, Collections.emptyList(), message, headers);
    }

    /**
     * Handles constraint violation exceptions from method level validations.
     *
     * @param ex ConstraintViolationException
     * @return ResponseEntity with ProblemDetail and 400 status
     */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
        Set<ConstraintViolation<?>> rawViolations = ex.getConstraintViolations();
        Set<ConstraintViolation<?>> violations = rawViolations != null
                ? rawViolations : Collections.emptySet();
        String details = violations.stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .collect(Collectors.joining("; "));
        String message = !details.isBlank() ? details
                : (ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage() : "Validation constraint violated");
        LOG.warn("Constraint violation: {}", message);
        List<Map<String, Object>> errors = violations.stream()
                .map(ValidationErrors::fromConstraintViolation)
                .toList();
        return buildProblemResponse(HttpStatus.BAD_REQUEST, BackofficeErrorCode.VALIDATION_ERROR,
                Collections.emptyMap(), errors, message, null);
    }

    /**
     * Handles Spring Security access denied exceptions.
     *
     * @param ex AccessDeniedException
     * @return ResponseEntity with ProblemDetail and 403 status
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
        LOG.warn("Access denied: {}", ex.getMessage());
        return buildProblemResponse(HttpStatus.FORBIDDEN, BackofficeErrorCode.FORBIDDEN,
                "Access denied: insufficient permissions");
    }

    /**
     * Handles denials raised by the authorization advisor.
     *
     * @param ex permission denial from the authorization starter
     * @return ResponseEntity with ProblemDetail and 403 status
     */
    @ExceptionHandler(PermissionDeniedException.class)
    public ResponseEntity<ProblemDetail> handlePermissionDenied(PermissionDeniedException ex) {
        LOG.warn("Permission denied by authorization advisor");
        return buildProblemResponse(HttpStatus.FORBIDDEN, BackofficeErrorCode.FORBIDDEN,
                "Access denied: insufficient permissions");
    }

    /**
     * Handles resource not found exceptions.
     *
     * @param ex NoSuchElementException
     * @return ResponseEntity with ProblemDetail and 404 status
     */
    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<ProblemDetail> handleNotFound(NoSuchElementException ex) {
        String message = ex.getMessage() != null ? ex.getMessage() : "Resource not found";
        LOG.warn("Resource not found: {}", message);
        return buildProblemResponse(HttpStatus.NOT_FOUND, BackofficeErrorCode.NOT_FOUND, message);
    }

    /**
     * Handles a global parameter missing from the registry (US-01 CA1).
     *
     * @param ex ParameterNotFoundException
     * @return ResponseEntity with ProblemDetail and 404 status
     */
    @ExceptionHandler(ParameterNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleParameterNotFound(ParameterNotFoundException ex) {
        LOG.warn("Parameter not found: {}", ex.getMessage());
        return buildProblemResponse(HttpStatus.NOT_FOUND, ex.getErrorCode(),
                ex.getParams(), Collections.emptyList(), ex.getMessage(), null);
    }

    /**
     * Handles semantic validation failure on parameter values.
     *
     * @param ex InvalidParameterValueException
     * @return ResponseEntity with ProblemDetail and 400 status
     */
    @ExceptionHandler(InvalidParameterValueException.class)
    public ResponseEntity<ProblemDetail> handleInvalidParameterValue(InvalidParameterValueException ex) {
        LOG.warn("Invalid parameter value: {}", ex.getMessage());
        return buildProblemResponse(HttpStatus.BAD_REQUEST, ex.getErrorCode(),
                ex.getParams(), ex.getErrors(), ex.getMessage(), null);
    }

    /**
     * Maps any BackofficeException subclass to ProblemDetail with its own status.
     *
     * @param ex BackofficeException thrown by any slice
     * @return ResponseEntity with ProblemDetail and the exception status
     */
    @ExceptionHandler(BackofficeException.class)
    public ResponseEntity<ProblemDetail> handleBackofficeException(BackofficeException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        HttpStatus resolvedStatus = status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
        String message = ex.getReason() != null ? ex.getReason() : resolvedStatus.getReasonPhrase();
        if (resolvedStatus.is5xxServerError()) {
            LOG.atError().setCause(ex).log("Backoffice server error ({})", resolvedStatus.value());
        } else {
            LOG.warn("Backoffice exception ({}): {}", resolvedStatus.value(), message);
        }
        ResponseEntity<ProblemDetail> response = buildProblemResponse(resolvedStatus, ex.getErrorCode(),
                ex.getParams(), ex.getErrors(), message, null);
        if (response.getBody() != null && ex.getErrorCode() == BackofficeErrorCode.ORGANIZATION_REQUIRED) {
            response.getBody().setType(URI.create("https://tpi.utn.frc/errors/organization-required"));
        } else if (response.getBody() != null && ex.getErrorCode() == BackofficeErrorCode.ORGANIZATION_MISMATCH) {
            response.getBody().setType(URI.create("https://tpi.utn.frc/errors/organization-mismatch"));
        }
        return response;
    }

    /**
     * Handles illegal arguments from client mistakes.
     *
     * @param ex IllegalArgumentException
     * @return ResponseEntity with ProblemDetail and 400 status
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ProblemDetail> handleBadRequestExceptions(IllegalArgumentException ex) {
        LOG.warn("Bad request exception: {}", ex.getMessage());
        return buildProblemResponse(HttpStatus.BAD_REQUEST, BackofficeErrorCode.BAD_REQUEST, ex.getMessage());
    }

    /**
     * Handles Spring ResponseStatusException.
     *
     * @param ex ResponseStatusException
     * @return ResponseEntity with ProblemDetail and corresponding status
     */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ProblemDetail> handleResponseStatusException(ResponseStatusException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        HttpStatus resolvedStatus = status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
        String message = ex.getReason() != null ? ex.getReason() : resolvedStatus.getReasonPhrase();
        LOG.warn("Response status exception ({}): {}", resolvedStatus, message);
        return buildProblemResponse(resolvedStatus, BackofficeErrorCode.fromHttpStatus(resolvedStatus), message);
    }

    /**
     * Catch-all handler for unhandled exceptions.
     *
     * @param ex unhandled exception
     * @return ResponseEntity with ProblemDetail and 500 status
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleGeneralException(Exception ex) {
        LOG.error("Unhandled exception caught: ", ex);
        return buildProblemResponse(HttpStatus.INTERNAL_SERVER_ERROR, BackofficeErrorCode.INTERNAL_ERROR,
                Collections.emptyMap(), Collections.emptyList(),
                "An internal server error occurred", null);
    }

    /**
     * Describes a field error without Spring's technical conversion text.
     *
     * @param fieldError validation or binding error of one field
     * @return message safe to return to the client
     */
    private String describeFieldError(FieldError fieldError) {
        if (fieldError.isBindingFailure()) {
            return "Parameter " + fieldError.getField() + " has an invalid format";
        }
        return fieldError.getDefaultMessage();
    }

    private ResponseEntity<ProblemDetail> buildProblemResponse(
            HttpStatus status, BackofficeErrorCode code, String detail) {
        return buildProblemResponse(status, code, Collections.emptyMap(), Collections.emptyList(), detail, null);
    }

    private ResponseEntity<ProblemDetail> buildProblemResponse(
            HttpStatus status, BackofficeErrorCode code,
            Map<String, Object> params, List<Map<String, Object>> errors,
            String detail, HttpHeaders headers) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
        problemDetail.setType(URI.create("about:blank"));
        problemDetail.setTitle(status.getReasonPhrase());
        problemDetail.setInstance(resolveInstanceUri());

        BackofficeErrorCode resolvedCode = code != null ? code : BackofficeErrorCode.fromHttpStatus(status);
        problemDetail.setProperty("code", resolvedCode.name());
        problemDetail.setProperty("params", params != null ? params : Collections.emptyMap());
        problemDetail.setProperty("errors", errors != null ? errors : Collections.emptyList());
        problemDetail.setProperty("timestamp", DateTimeFormatter.ISO_INSTANT.format(clock.instant()));

        // Backward compatibility with legacy ErrorApi and existing frontend
        problemDetail.setProperty("error", status.getReasonPhrase());
        problemDetail.setProperty("message", detail);

        HttpHeaders responseHeaders = new HttpHeaders();
        if (headers != null) {
            responseHeaders.putAll(headers);
        }
        responseHeaders.setContentType(MediaType.APPLICATION_PROBLEM_JSON);

        return ResponseEntity.status(status).headers(responseHeaders).body(problemDetail);
    }

    private static URI resolveInstanceUri() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes servletAttrs) {
            HttpServletRequest req = servletAttrs.getRequest();
            if (req != null && req.getRequestURI() != null) {
                try {
                    return URI.create(req.getRequestURI());
                } catch (IllegalArgumentException ignored) {
                    return URI.create("about:blank");
                }
            }
        }
        return URI.create("about:blank");
    }
}
