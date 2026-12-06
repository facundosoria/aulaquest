package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Translates Spring Security rejections into RFC 9457 ProblemDetail payloads.
 * GlobalExceptionHandler cannot reach them: they happen in the filter
 * chain, before the DispatcherServlet takes part.
 */
public final class ErrorApiSecurityHandler
        implements AuthenticationEntryPoint, AccessDeniedHandler {

    /** Message returned when the edge does not recognize an identity. */
    private static final String UNAUTHORIZED_MESSAGE =
            "Missing or invalid credentials";

    /** Message returned when the identity lacks permissions. */
    private static final String FORBIDDEN_MESSAGE =
            "Access denied: insufficient permissions";

    /** Logger of the security error handler. */
    private static final Logger LOG =
            LoggerFactory.getLogger(ErrorApiSecurityHandler.class);

    /** Serializer used to write the ProblemDetail body. */
    private final ObjectMapper objectMapper;

    /** System clock used for timestamp generation. */
    private final Clock clock;

    /**
     * Constructs the handler injecting the serializer.
     *
     * @param mapper Jackson object mapper
     */
    public ErrorApiSecurityHandler(ObjectMapper mapper) {
        this(mapper, Clock.systemUTC());
    }

    /**
     * Test constructor with explicit clock.
     *
     * @param mapper Jackson object mapper
     * @param systemClock system clock for test reproducibility
     */
    public ErrorApiSecurityHandler(ObjectMapper mapper, Clock systemClock) {
        this.objectMapper = mapper;
        this.clock = systemClock != null ? systemClock : Clock.systemUTC();
    }

    /**
     * Answers 401 ProblemDetail when the request carries no valid identity.
     *
     * @param request rejected HTTP request
     * @param response HTTP response to fill
     * @param authException cause of the rejection
     */
    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        LOG.warn("Request without a valid Gateway identity");
        write(request, response, HttpStatus.UNAUTHORIZED,
                BackofficeErrorCode.UNAUTHENTICATED, UNAUTHORIZED_MESSAGE);
    }

    /**
     * Answers 403 ProblemDetail when the identity is not enough for the resource.
     *
     * @param request rejected HTTP request
     * @param response HTTP response to fill
     * @param accessDeniedException cause of the rejection
     */
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) throws IOException {
        LOG.warn("Access denied by local authorization");
        write(request, response, HttpStatus.FORBIDDEN,
                BackofficeErrorCode.FORBIDDEN, FORBIDDEN_MESSAGE);
    }

    // Writes the ProblemDetail body to the HTTP response.
    private void write(HttpServletRequest request, HttpServletResponse response,
                       HttpStatus status, BackofficeErrorCode code, String message)
            throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "about:blank");
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", message);
        body.put("instance", request != null ? request.getRequestURI() : null);
        body.put("code", code.name());
        body.put("params", Collections.emptyMap());
        body.put("errors", Collections.emptyList());
        body.put("timestamp", DateTimeFormatter.ISO_INSTANT.format(clock.instant()));

        // Backward compatibility with legacy ErrorApi and current frontend
        body.put("error", status.getReasonPhrase());
        body.put("message", message);

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(objectMapper.writeValueAsString(body));
    }
}
