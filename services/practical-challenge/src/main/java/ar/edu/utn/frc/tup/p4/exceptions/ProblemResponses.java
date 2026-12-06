package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The single builder of the {@code application/problem+json} body (RFC 9457)
 * every exception handler of the service answers with, so the shape of an
 * error is decided in one place.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ProblemResponses {

    /**
     * Prefix shared by every {@code type} this service returns, per the
     * API gateway contract.
     */
    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    /** Logger of the conflicts, which the caller sees only as a status and a message. */
    private static final Logger LOG = LoggerFactory.getLogger(ProblemResponses.class);

    private ProblemResponses() {
    }

    /**
     * Builds a problem response whose title is the reason phrase of the status.
     * @param status the HTTP status of the response
     * @param typeSlug the slug appended to the shared type prefix, or {@code null} for a
     *        problem with no {@code type} and no {@code detail}
     * @param message the message of the problem
     * @return the response with the problem body
     */
    public static ResponseEntity<ErrorApi> problem(HttpStatus status, String typeSlug, String message) {
        return problem(status, typeSlug, status.getReasonPhrase(), message);
    }

    /**
     * Builds a problem response with its own title.
     * @param status the HTTP status of the response
     * @param typeSlug the slug appended to the shared type prefix, or {@code null} for a
     *        problem with no {@code type} and no {@code detail}
     * @param title the short title of the problem
     * @param message the message of the problem
     * @return the response with the problem body
     */
    public static ResponseEntity<ErrorApi> problem(HttpStatus status, String typeSlug, String title, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body(status, typeSlug, title, message));
    }

    /**
     * Builds only the body of a problem, for a handler that has to add headers of its own.
     * @param status the HTTP status of the response
     * @param typeSlug the slug appended to the shared type prefix, or {@code null} for a
     *        problem with no {@code type} and no {@code detail}
     * @param title the short title of the problem
     * @param message the message of the problem
     * @return the problem body
     */
    public static ErrorApi body(HttpStatus status, String typeSlug, String title, String message) {
        return body(status, null, typeSlug, title, message, Map.of(), List.of());
    }

    /**
     * Builds a coded problem response whose {@code type} is the legacy slug of the code.
     * @param status the HTTP status of the response
     * @param code the stable error code, which must hold a legacy slug
     * @param message the message of the problem
     * @return the response with the problem body
     */
    public static ResponseEntity<ErrorApi> coded(HttpStatus status, PracticalErrorCode code, String message) {
        return coded(status, code, code.legacySlug(), message);
    }

    /**
     * Builds a coded problem response with an explicit {@code type} slug.
     * @param status the HTTP status of the response
     * @param code the stable error code
     * @param typeSlug the legacy slug appended to the shared type prefix
     * @param message the message of the problem
     * @return the response with the problem body
     */
    public static ResponseEntity<ErrorApi> coded(HttpStatus status, PracticalErrorCode code, String typeSlug,
            String message) {
        return coded(status, code, typeSlug, message, Map.of());
    }

    /**
     * Builds a coded problem response with parameters.
     * @param status the HTTP status of the response
     * @param code the stable error code
     * @param typeSlug the legacy slug appended to the shared type prefix
     * @param message the message of the problem
     * @param params the camelCase parameters of the error
     * @return the response with the problem body
     */
    public static ResponseEntity<ErrorApi> coded(HttpStatus status, PracticalErrorCode code, String typeSlug,
            String message, Map<String, Object> params) {
        return coded(status, code, typeSlug, status.getReasonPhrase(), message, params, List.of());
    }

    /**
     * Builds a coded problem response with every member.
     * @param status the HTTP status of the response
     * @param code the stable error code
     * @param typeSlug the legacy slug appended to the shared type prefix
     * @param title the short title of the problem
     * @param message the message of the problem
     * @param params the camelCase parameters of the error
     * @param errors the invalid fields of a validation error
     * @return the response with the problem body
     */
    public static ResponseEntity<ErrorApi> coded(HttpStatus status, PracticalErrorCode code, String typeSlug,
            String title, String message, Map<String, Object> params, List<ErrorFieldApi> errors) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body(status, code, typeSlug, title, message, params, errors));
    }

    /**
     * Builds only the body of a coded problem, for a handler that adds headers of its own.
     * @param status the HTTP status of the response
     * @param code the stable error code, or {@code null} for an uncoded problem
     * @param typeSlug the legacy slug appended to the shared type prefix, or {@code null}
     * @param title the short title of the problem
     * @param message the message of the problem
     * @param params the camelCase parameters of the error
     * @param errors the invalid fields of a validation error
     * @return the problem body
     */
    public static ErrorApi body(HttpStatus status, PracticalErrorCode code, String typeSlug, String title,
            String message, Map<String, Object> params, List<ErrorFieldApi> errors) {
        if (status == HttpStatus.CONFLICT) {
            // A 409 reaches other services as "the service does not answer" when they translate it, so the exact
            // reason is recorded here, next to the request the logging context already identifies.
            LOG.warn("HTTP_409 instance={} code={} type={} detail={}", currentInstance(),
                    code == null ? null : code.code(), typeSlug, message);
        }
        ErrorApi.ErrorApiBuilder body = ErrorApi.builder()
                .timestamp(Instant.now().toString())
                .status(status.value())
                .error(title)
                .title(title)
                .instance(currentInstance())
                .message(message)
                .params(new LinkedHashMap<>(params))
                .errors(new ArrayList<>(errors));
        if (code != null) {
            body.code(code.code());
        }
        if (params.get("component") instanceof String component) {
            body.component(component);
        }
        if (typeSlug != null) {
            body.type(TYPE_PREFIX + typeSlug).detail(message);
        }
        return body.build();
    }

    /**
     * Resolves the URI of the request bound to the current thread.
     * @return the request URI, or {@code null} when no request is bound
     */
    public static String currentInstance() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            return servlet.getRequest().getRequestURI();
        }
        return null;
    }
}
