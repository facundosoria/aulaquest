package com.utn.socialnotifications.common.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;

/**
 * Builds every error body of the service in the common contract shape: RFC 9457 fields plus
 * {@code code}, {@code params}, {@code errors} and {@code timestamp}.
 *
 * <p>All advices and the Spring Security handlers go through here, so the shape cannot drift between
 * them. {@code params} and {@code errors} are plain maps on purpose: the application serializes JSON in
 * snake_case, and a record here would have its camelCase keys ({@code courseId}) renamed.
 */
public final class Problems {

    /** Header the gateway forwards with the request id. */
    public static final String REQUEST_ID_HEADER = "X-Request-Id";

    /** Writes flattened problems; keys are written as given, never renamed. */
    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpStatusCode status;

    private final NotificationsErrorCode code;

    private URI type;

    private String title;

    private String detail;

    private Map<String, Object> params = Map.of();

    private List<Map<String, Object>> errors = List.of();

    private final Map<String, Object> legacy = new LinkedHashMap<>();

    private Problems(final HttpStatusCode statusCode, final NotificationsErrorCode errorCode) {
        this.status = statusCode;
        this.code = errorCode;
    }

    /**
     * Starts a problem with the code's default status.
     *
     * @param code error code.
     * @return builder.
     */
    public static Problems of(final NotificationsErrorCode code) {
        return new Problems(code.status(), code);
    }

    /**
     * Starts a problem with an explicit status.
     *
     * @param status HTTP status.
     * @param code error code.
     * @return builder.
     */
    public static Problems of(final HttpStatusCode status, final NotificationsErrorCode code) {
        return new Problems(status, code);
    }

    /**
     * Builds the generic 404 shared by absent and cross-organization resources.
     *
     * @param request current request, may be {@code null}.
     * @param clock timestamp source.
     * @return generic resource problem.
     */
    public static ProblemDetail resourceNotFound(final HttpServletRequest request, final Clock clock) {
        return of(org.springframework.http.HttpStatus.NOT_FOUND, NotificationsErrorCode.ROUTE_NOT_FOUND)
                .type(ErrorTypes.ROUTE_NOT_FOUND)
                .title("Resource not found")
                .detail("The requested resource does not exist.")
                .build(request, clock);
    }

    /**
     * Sets the {@code type} URI. Without it the problem keeps {@code about:blank}.
     *
     * @param value type URI, may be {@code null}.
     * @return this builder.
     */
    public Problems type(final URI value) {
        this.type = value;
        return this;
    }

    /**
     * Sets the {@code title}. Without it the status reason phrase is used.
     *
     * @param value title.
     * @return this builder.
     */
    public Problems title(final String value) {
        this.title = value;
        return this;
    }

    /**
     * Sets the {@code detail}: text for humans and debugging, never internal data.
     *
     * @param value detail.
     * @return this builder.
     */
    public Problems detail(final String value) {
        this.detail = value;
        return this;
    }

    /**
     * Sets the variable data of the message, with camelCase keys.
     *
     * @param value params, may be {@code null}.
     * @return this builder.
     */
    public Problems params(final Map<String, Object> value) {
        this.params = value == null ? Map.of() : value;
        return this;
    }

    /**
     * Sets the per-field validation entries.
     *
     * @param value entries built with {@link FieldErrors}, may be {@code null}.
     * @return this builder.
     */
    public Problems errors(final List<Map<String, Object>> value) {
        this.errors = value == null ? List.of() : value;
        return this;
    }

    /**
     * Adds a field the frontend reads today ({@code reason}, {@code error}, {@code message}). Kept during
     * the migration and removed once the frontend reads {@code code}.
     *
     * @param name field name, as it travels today.
     * @param value field value.
     * @return this builder.
     */
    public Problems legacy(final String name, final Object value) {
        legacy.put(name, value);
        return this;
    }

    /**
     * Builds the problem for a servlet request.
     *
     * @param request current request, may be {@code null}.
     * @return the problem detail.
     */
    public ProblemDetail build(final HttpServletRequest request) {
        return build(request, Clock.systemUTC());
    }

    /**
     * Builds the problem for a servlet request with an explicit timestamp source.
     *
     * @param request current request, may be {@code null}.
     * @param clock timestamp source.
     * @return the problem detail.
     */
    public ProblemDetail build(final HttpServletRequest request, final Clock clock) {
        return build(request == null ? null : request.getRequestURI(),
                request == null ? null : request.getHeader(REQUEST_ID_HEADER), clock);
    }

    /**
     * Builds the problem.
     *
     * @param instance request path, may be {@code null}.
     * @param requestId gateway request id, may be {@code null}.
     * @return the problem detail.
     */
    public ProblemDetail build(final String instance, final String requestId) {
        return build(instance, requestId, Clock.systemUTC());
    }

    /**
     * Builds the problem with an explicit timestamp source.
     *
     * @param instance request path, may be {@code null}.
     * @param requestId gateway request id, may be {@code null}.
     * @param clock timestamp source.
     * @return the problem detail.
     */
    public ProblemDetail build(final String instance, final String requestId, final Clock clock) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        if (type != null) {
            problem.setType(type);
        }
        if (title != null) {
            problem.setTitle(title);
        }
        problem.setDetail(detail != null ? detail : problem.getTitle());
        if (instance != null) {
            problem.setInstance(URI.create(instance));
        }
        if (requestId != null) {
            problem.setProperty("requestId", requestId);
        }
        problem.setProperty("code", code.name());
        problem.setProperty("params", params);
        problem.setProperty("errors", errors);
        problem.setProperty("timestamp", clock.instant().truncatedTo(ChronoUnit.SECONDS).toString());
        legacy.forEach(problem::setProperty);
        return problem;
    }

    /**
     * Flattens a problem into the JSON object it is written as, for code paths that write the response
     * by hand (Spring Security handlers).
     *
     * @param problem problem detail.
     * @return ordered map with the standard fields first.
     */
    public static Map<String, Object> toMap(final ProblemDetail problem) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", problem.getType() == null ? "about:blank" : problem.getType().toString());
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        body.put("detail", problem.getDetail());
        if (problem.getInstance() != null) {
            body.put("instance", problem.getInstance().toString());
        }
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        return body;
    }

    /**
     * Serializes a problem as the JSON object it is written as.
     *
     * @param problem problem detail.
     * @return UTF-8 JSON bytes.
     * @throws IOException when it cannot be serialized.
     */
    public static byte[] toJson(final ProblemDetail problem) throws IOException {
        return JSON.writeValueAsBytes(toMap(problem));
    }

    /**
     * Writes a problem as the response body, for servlet filters and security handlers that run
     * outside Spring MVC.
     *
     * @param problem problem detail.
     * @param response response to write.
     * @throws IOException when the body cannot be written.
     */
    public static void write(final ProblemDetail problem, final HttpServletResponse response) throws IOException {
        response.setStatus(problem.getStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        JSON.writeValue(response.getWriter(), toMap(problem));
    }
}
