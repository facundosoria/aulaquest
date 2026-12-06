package ar.edu.utn.frc.tup.p4.platform.web;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Creates and serializes RFC 9457 problem details for every HTTP layer. Every problem carries
 * the members of the platform common error contract (issue #270): a stable {@code code}, its
 * {@code params}, the {@code errors} of each invalid field and a UTC {@code timestamp}.
 */
@SuppressWarnings("PMD.CommentSize")
@Component
public final class ProblemDetailsFactory {

    /** Platform namespace for stable problem types. */
    private static final String TYPE_BASE = "https://tpi.utn.frc/errors/";

    /** Gateway contract for a propagated request identifier. */
    private static final Pattern VALID_REQUEST_ID =
            Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /** Default retry delay, in seconds, advertised for temporarily unavailable dependencies. */
    private static final int RETRY_AFTER = 5;

    /** Standard parameter with the retry delay; the {@code Retry-After} header is read from it. */
    public static final String RETRY_AFTER_SECONDS = "retryAfterSeconds";

    /** Contract member with the stable error code. */
    public static final String CODE = "code";

    /** Contract member with the variable data of the message. */
    public static final String PARAMS = "params";

    /** Contract member with one entry per invalid field. */
    public static final String ERRORS = "errors";

    /** Contract member with the UTC instant of the failure. */
    public static final String TIMESTAMP = "timestamp";

    /** JSON serializer configured by Spring Boot. */
    private final ObjectMapper objectMapper;

    /** Creates the shared problem factory.
     * @param mapper application JSON serializer
     */
    public ProblemDetailsFactory(ObjectMapper mapper) {
        this.objectMapper = mapper;
    }

    /** Builds an RFC 9457 response.
     * @param status HTTP status
     * @param type stable type slug
     * @param title human-readable summary
     * @param detail fixed sanitized explanation
     * @param request original client request
     * @return problem response using {@code application/problem+json}
     */
    public ResponseEntity<ProblemDetail> response(
            HttpStatus status,
            String type,
            String title,
            String detail,
            HttpServletRequest request) {
        return response(status, type, title, detail, request, EngineErrorCode.forStatus(status), Map.of());
    }

    /** Builds an RFC 9457 response with an explicit contract code.
     * @param status HTTP status
     * @param type stable type slug
     * @param title human-readable summary
     * @param detail fixed sanitized explanation
     * @param request original client request
     * @param code stable contract code
     * @param params variable data of the message, named in camelCase
     * @return problem response using {@code application/problem+json}
     */
    public ResponseEntity<ProblemDetail> response(
            HttpStatus status,
            String type,
            String title,
            String detail,
            HttpServletRequest request,
            EngineErrorCode code,
            Map<String, ?> params) {
        return entity(create(status, type, title, detail, request, code, params));
    }

    /** Wraps a problem in its response, advertising the retry delay its params carry.
     * @param problem populated problem detail
     * @return problem response using {@code application/problem+json}
     */
    public ResponseEntity<ProblemDetail> entity(ProblemDetail problem) {
        return entityResponse(problem, retryAfter(problem).orElse(null));
    }

    /** Wraps a problem in its response, preferring the retry hint of its owner.
     * @param problem populated problem detail
     * @param retryAfterHeader upstream Retry-After, or null when the owner sent none
     * @return problem response using {@code application/problem+json}
     */
    public ResponseEntity<ProblemDetail> entity(ProblemDetail problem, String retryAfterHeader) {
        String retryAfter = retryAfterHeader;
        if (retryAfter == null || retryAfter.isBlank()) {
            retryAfter = retryAfterParameter(problem).orElse(null);
        }
        return entityResponse(problem, retryAfter);
    }

    /** Builds a reusable problem body.
     * @param status HTTP status
     * @param type stable type slug
     * @param title human-readable summary
     * @param detail fixed sanitized explanation
     * @param request original client request
     * @return populated problem detail
     */
    public ProblemDetail create(
            HttpStatus status,
            String type,
            String title,
            String detail,
            HttpServletRequest request) {
        return create(status, type, title, detail, request, EngineErrorCode.forStatus(status), Map.of());
    }

    /** Builds a reusable problem body with an explicit contract code.
     * @param status HTTP status
     * @param type stable type slug
     * @param title human-readable summary
     * @param detail fixed sanitized explanation
     * @param request original client request
     * @param code stable contract code
     * @param params variable data of the message, named in camelCase
     * @return populated problem detail
     */
    public ProblemDetail create(
            HttpStatus status,
            String type,
            String title,
            String detail,
            HttpServletRequest request,
            EngineErrorCode code,
            Map<String, ?> params) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_BASE + type));
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        addRequestId(problem, request.getHeader(IdentityHeaders.REQUEST_ID));
        problem.setProperty(CODE, code.name());
        problem.setProperty(PARAMS, contractParams(status, params));
        problem.setProperty(ERRORS, List.of());
        problem.setProperty(TIMESTAMP, Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        return problem;
    }

    /** Writes a problem from a filter or security handler.
     * @param response servlet response
     * @param request original client request
     * @param status HTTP status
     * @param type stable type slug
     * @param title human-readable summary
     * @param detail fixed sanitized explanation
     * @throws IOException when the response cannot be written
     */
    public void write(
            HttpServletResponse response,
            HttpServletRequest request,
            HttpStatus status,
            String type,
            String title,
            String detail) throws IOException {
        write(response, request, status, type, title, detail, EngineErrorCode.forStatus(status));
    }

    /** Writes a problem with an explicit contract code from a filter or security handler.
     * @param response servlet response
     * @param request original client request
     * @param status HTTP status
     * @param type stable type slug
     * @param title human-readable summary
     * @param detail fixed sanitized explanation
     * @param code stable contract code
     * @throws IOException when the response cannot be written
     */
    public void write(
            HttpServletResponse response,
            HttpServletRequest request,
            HttpStatus status,
            String type,
            String title,
            String detail,
            EngineErrorCode code) throws IOException {
        write(response, create(status, type, title, detail, request, code, Map.of()));
    }

    /** Serializes an already populated problem from a filter or security handler.
     * @param response servlet response
     * @param problem populated problem detail, usually from {@code create}
     * @throws IOException when the response cannot be written
     */
    public void write(HttpServletResponse response, ProblemDetail problem) throws IOException {
        response.setStatus(problem.getStatus());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        retryAfter(problem).ifPresent(seconds -> response.setHeader(HttpHeaders.RETRY_AFTER, seconds));
        objectMapper.writeValue(response.getOutputStream(), problem);
    }

    /**
     * Copies the caller parameters and adds the standard {@code retryAfterSeconds} to every
     * unavailable dependency, matching the {@code Retry-After} header.
     *
     * @param status HTTP status of the problem
     * @param params variable data the caller named
     * @return contract parameters of the problem
     */
    private static Map<String, Object> contractParams(HttpStatus status, Map<String, ?> params) {
        Map<String, Object> values = new LinkedHashMap<>(params);
        if (status == HttpStatus.SERVICE_UNAVAILABLE) {
            values.putIfAbsent(RETRY_AFTER_SECONDS, RETRY_AFTER);
        }
        return values;
    }

    /**
     * Retry delay of an unavailable dependency, taken from the problem's own params so the
     * {@code Retry-After} header and {@code params.retryAfterSeconds} never disagree.
     *
     * @param problem populated problem detail
     * @return header value in seconds, or empty when the problem advertises no retry
     */
    private static Optional<String> retryAfter(ProblemDetail problem) {
        if (problem.getStatus() != HttpStatus.SERVICE_UNAVAILABLE.value()) {
            return Optional.empty();
        }
        return retryAfterParameter(problem);
    }

    private static Optional<String> retryAfterParameter(ProblemDetail problem) {
        if (problem.getProperties() == null
                || !(problem.getProperties().get(PARAMS) instanceof Map<?, ?> params)) {
            return Optional.empty();
        }
        return Optional.ofNullable(params.get(RETRY_AFTER_SECONDS)).map(String::valueOf);
    }

    private static ResponseEntity<ProblemDetail> entityResponse(ProblemDetail problem, String retryAfter) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(problem.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (retryAfter != null && !retryAfter.isBlank()) {
            builder.header(HttpHeaders.RETRY_AFTER, retryAfter);
        }
        return builder.body(problem);
    }

    /**
     * Adds the caller request id to an existing problem without replacing any of its members.
     *
     * @param problem populated problem detail
     * @param request original client request
     */
    void addRequestId(ProblemDetail problem, HttpServletRequest request) {
        addRequestId(problem, request.getHeader(IdentityHeaders.REQUEST_ID));
    }

    private void addRequestId(ProblemDetail problem, String requestId) {
        if (requestId != null && VALID_REQUEST_ID.matcher(requestId).matches()) {
            problem.setProperty("request_id", requestId);
        }
    }
}
