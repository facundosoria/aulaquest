package com.utn.tpi.roadmap.common.web;

import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Errores como Problem Details (RFC 7807/9457) con {@code trace_id},
 * {@code code}, {@code params}, {@code errors} y {@code timestamp} (#214).
 */
@RestControllerAdvice
@NoArgsConstructor
@Slf4j
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    /** Nombre de la propiedad code en ProblemDetail. */
    private static final String PROPERTY_CODE = "code";

    /** Nombre de la propiedad params en ProblemDetail. */
    private static final String PROPERTY_PARAMS = "params";

    /** Nombre de la propiedad errors en ProblemDetail. */
    private static final String PROPERTY_ERRORS = "errors";

    /** Nombre de la propiedad timestamp en ProblemDetail. */
    private static final String PROPERTY_TIMESTAMP = "timestamp";

    /**
     * 403 por rol insuficiente en {@code @PreAuthorize}.
     * @param ex excepción de Spring Security
     * @param request request en curso
     * @return Problem Details 403 con código FORBIDDEN
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Object> accessDenied(AccessDeniedException ex, WebRequest request) {
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.FORBIDDEN);
        problem.setProperty(PROPERTY_CODE, RoadmapErrorCode.FORBIDDEN.name());
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.FORBIDDEN, request);
    }

    /**
     * Excepción no prevista: 500 {@code INTERNAL_ERROR}, sin detalles internos.
     * @param ex excepción inesperada
     * @param request request en curso
     * @return Problem Details 500
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> unexpected(Exception ex, WebRequest request) {
        log.error("error no previsto trace_id={}",
                TraceId.from(request.getHeader("traceparent"), request.getHeader("X-Request-Id")), ex);
        ProblemDetail problem = ProblemDetail.forStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        problem.setProperty(PROPERTY_CODE, RoadmapErrorCode.INTERNAL_ERROR.name());
        return handleExceptionInternal(ex, problem, new HttpHeaders(), HttpStatus.INTERNAL_SERVER_ERROR, request);
    }

    @Override
    protected final ResponseEntity<Object> handleErrorResponseException(
            ErrorResponseException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (ex instanceof ApiException apiEx) {
            ErrorCatalog.ResolvedError resolved = ErrorCatalog.resolve(apiEx.getMessageKey(), apiEx.getArgs());
            ProblemDetail problem = ex.getBody();
            problem.setProperty(PROPERTY_CODE, resolved.code());
            problem.setProperty(PROPERTY_PARAMS, resolved.params());
        }
        return super.handleErrorResponseException(ex, headers, status, request);
    }

    @Override
    protected final ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        ProblemDetail problem = ex.getBody();
        problem.setProperty(PROPERTY_CODE, RoadmapErrorCode.VALIDATION_ERROR.name());
        problem.setProperty(PROPERTY_PARAMS, Map.of());
        problem.setProperty(PROPERTY_ERRORS, ValidationErrorMapper.details(ex.getBindingResult()));
        return handleExceptionInternal(ex, problem, headers, status, request);
    }

    @Override
    protected final ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // Campo libre o tipo de nodo fuera del catálogo: código propio (T-18.7).
        // El resto de los cuerpos ilegibles sigue como 400 BAD_REQUEST.
        return ClosedSchemaErrors.translate(ex)
                .map(error -> handleErrorResponseException(error, headers, error.getStatusCode(), request))
                .orElseGet(() -> super.handleHttpMessageNotReadable(ex, headers, status, request));
    }

    @Override
    protected final ResponseEntity<Object> createResponseEntity(Object body, HttpHeaders headers,
                                                                HttpStatusCode statusCode, WebRequest request) {
        if (body instanceof ProblemDetail problem) {
            String traceId = TraceId.from(request.getHeader("traceparent"), request.getHeader("X-Request-Id"));
            if (traceId != null) {
                problem.setProperty("trace_id", traceId);
            }
            putIfAbsent(problem, PROPERTY_CODE, GenericErrorCodes.code(statusCode));
            putIfAbsent(problem, PROPERTY_PARAMS, GenericErrorCodes.params(statusCode, request));
            putIfAbsent(problem, PROPERTY_ERRORS, List.of());
            putIfAbsent(problem, PROPERTY_TIMESTAMP, Instant.now().toString());
        }
        return super.createResponseEntity(body, headers, statusCode, request);
    }

    private static void putIfAbsent(ProblemDetail problem, String name, Object value) {
        if (problem.getProperties() == null || !problem.getProperties().containsKey(name)) {
            problem.setProperty(name, value);
        }
    }
}
