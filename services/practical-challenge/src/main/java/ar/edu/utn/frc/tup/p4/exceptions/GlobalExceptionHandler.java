package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import lombok.NoArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.ErrorResponse;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The advice of last resort. It answers every failure no scoped advice handled with the common
 * {@code application/problem+json} body, so an unmapped route, a wrong method or an unexpected
 * exception never falls back to the default error page or leaks an internal message. Advices
 * scoped to a controller run first (see {@link #SCOPED_ADVICE_ORDER}). Security exceptions are
 * rethrown, so Spring Security keeps answering 401 and 403.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class GlobalExceptionHandler {

    /**
     * Order of the advices scoped to a controller. It is a notch ahead of this advice, which is
     * the last one, so a scoped advice always wins regardless of the order beans are registered.
     */
    public static final int SCOPED_ADVICE_ORDER = Ordered.LOWEST_PRECEDENCE - 1;

    /** Logger of the causes the answer hides. */
    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Answers any exception nobody else handled with a 500 that never shows its message.
     * A framework exception that already knows its status keeps it.
     * @param exception the unhandled exception
     * @return the generic problem
     */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ErrorApi> unexpected(Exception exception) {
        if (exception instanceof ErrorResponse known) {
            return GenericErrors.forStatus(known.getStatusCode(), known.getHeaders());
        }
        LOG.error("Unhandled exception", exception);
        return GenericErrors.forStatus(HttpStatus.INTERNAL_SERVER_ERROR, HttpHeaders.EMPTY);
    }

    /**
     * Hands a security exception back, so Spring Security answers 401 or 403 itself.
     * This handler is {@code void} on purpose: it has no body of its own and rethrows, so the
     * authentication entry point and the access-denied handler of Spring Security write the
     * {@code ErrorApi} answer of the 401 or 403.
     * @param exception the access or authentication failure
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    void security(RuntimeException exception) {
        throw exception;
    }

    /**
     * Answers a route that matches no handler and no static resource.
     * @param exception the missing resource
     * @return the 404 problem
     */
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ErrorApi> routeNotFound(NoResourceFoundException exception) {
        return GenericErrors.forStatus(HttpStatus.NOT_FOUND, HttpHeaders.EMPTY);
    }

    /**
     * Answers a method the route does not support, keeping the {@code Allow} header.
     * @param exception the unsupported method
     * @return the 405 problem
     */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ErrorApi> methodNotAllowed(HttpRequestMethodNotSupportedException exception) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("method", exception.getMethod());
        Set<HttpMethod> allowed = exception.getSupportedHttpMethods();
        if (allowed != null && !allowed.isEmpty()) {
            params.put("allowed", allowed.stream().map(HttpMethod::name).sorted().toList());
        }
        return GenericErrors.response(HttpStatus.METHOD_NOT_ALLOWED, PracticalErrorCode.METHOD_NOT_ALLOWED,
                GenericErrors.messageFor(PracticalErrorCode.METHOD_NOT_ALLOWED), params, exception.getHeaders());
    }

    /**
     * Answers a request whose {@code Accept} header cannot be satisfied.
     * @param exception the unacceptable media type
     * @return the 406 problem
     */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    ResponseEntity<ErrorApi> notAcceptable(HttpMediaTypeNotAcceptableException exception) {
        return GenericErrors.forStatus(HttpStatus.NOT_ACCEPTABLE, HttpHeaders.EMPTY);
    }

    /**
     * Answers a request body of a content type the route does not read.
     * @param exception the unsupported media type
     * @return the 415 problem
     */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<ErrorApi> unsupportedMediaType(HttpMediaTypeNotSupportedException exception) {
        return GenericErrors.forStatus(HttpStatus.UNSUPPORTED_MEDIA_TYPE, exception.getHeaders());
    }

    /**
     * Answers a request parameter of the wrong type.
     * @param exception the type mismatch
     * @return the 400 problem naming the parameter
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ErrorApi> parameterMismatch(MethodArgumentTypeMismatchException exception) {
        return GenericErrors.response(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST,
                "A request parameter has an invalid value.", Map.of("parameter", exception.getName()),
                HttpHeaders.EMPTY);
    }

    /**
     * Answers a request that lacks a required parameter.
     * @param exception the missing parameter
     * @return the 400 problem naming the parameter
     */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    ResponseEntity<ErrorApi> missingParameter(MissingServletRequestParameterException exception) {
        return GenericErrors.response(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST,
                "A required request parameter is missing.", Map.of("parameter", exception.getParameterName()),
                HttpHeaders.EMPTY);
    }

    /**
     * Answers a body that failed Bean Validation, listing every invalid field.
     * @param exception the validation failure
     * @return the 400 problem with {@code errors[]}
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorApi> invalidBody(MethodArgumentNotValidException exception) {
        return ProblemResponses.coded(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                PracticalErrorCode.VALIDATION_ERROR.legacySlug(), HttpStatus.BAD_REQUEST.getReasonPhrase(),
                "The submitted data is not valid", Map.of(),
                ValidationErrors.fields(exception.getBindingResult().getFieldErrors()));
    }

    /**
     * Answers a language the deployment does not serve.
     * @param exception the rejection
     * @return the 422 problem with the stable code
     */
    @ExceptionHandler(UnsupportedLanguageException.class)
    ResponseEntity<ErrorApi> unsupportedLanguage(UnsupportedLanguageException exception) {
        return LanguageErrors.unsupported(exception);
    }

    /**
     * Answers a body that cannot be read, without echoing it.
     * @param exception the unreadable body
     * @return the 400 problem
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorApi> unreadableBody(HttpMessageNotReadableException exception) {
        java.util.Optional<ResponseEntity<ErrorApi>> language = LanguageErrors.fromUnreadable(exception);
        if (language.isPresent()) {
            return language.get();
        }
        return GenericErrors.response(HttpStatus.BAD_REQUEST, PracticalErrorCode.BAD_REQUEST,
                "The request body is not readable.", Map.of(), HttpHeaders.EMPTY);
    }
}
