package ar.edu.utn.frc.tup.p4.platform.web;

import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.security.AgentContext;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.lang.NonNull;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Second wall for requests that the Gateway marked as coming from an AI agent. The Gateway strips any
 * client-sent {@code X-Agent-Client-Id} and sets it only from a signed agent token, so its presence
 * identifies an agent request. The Gateway allowlist is the real control; this filter backs it up for
 * what a route allowlist cannot see (the body) and denies every route outside the agent surface.
 *
 * <p>A request that omits the header is treated as a human one and passes through unchanged. That is only
 * safe while the Gateway is the single ingress of this service: a caller that reaches the service directly
 * can omit the header.
 *
 * <p>The guard reads {@code X-Agent-Client-Id} from the request itself, not from {@link AgentContext}, so it
 * does not depend on running after {@code GatewayIdentityFilter}: a present header, even a blank one, marks
 * an agent request (fail closed). {@link AgentContext} is used only to enrich the rejection logs.
 *
 * <p>Agent scopes ({@code X-Agent-Scopes}, for example {@code agent.read} versus {@code agent.draft}) are not
 * checked here by design: the Gateway agent allowlist enforces them per route. This filter only narrows what
 * an agent may do on routes the Gateway already let through.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyStaticImports"})
public final class AgentRequestGuardFilter extends OncePerRequestFilter {

    /** HTTP method of the reads. */
    private static final String GET = "GET";

    /** HTTP method of the draft creation. */
    private static final String POST = "POST";

    /** Grade aggregates of a cohort: counts and statistics, never a student. */
    private static final String GRADE_SUMMARY = "/courses/{id}/grades/summary";

    /** Agent routes: method and path under the private prefix, {@code {id}} matches one segment. */
    static final List<AgentRoute> ALLOWED_ROUTES = List.of(
            new AgentRoute(GET, "/challenges"),
            new AgentRoute(GET, "/challenges/authoring-parameters"),
            new AgentRoute(GET, "/challenges/{id}"),
            new AgentRoute(GET, "/challenges/{id}/summary"),
            new AgentRoute(GET, "/challenges/{id}/versiones"),
            new AgentRoute(GET, "/challenges/{id}/versiones/{number}"),
            new AgentRoute(GET, GRADE_SUMMARY),
            new AgentRoute(POST, "/challenges"));

    /** Canonical textual UUID; a literal such as {@code me} or a smuggled character never matches. */
    private static final Pattern UUID_SEGMENT =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Digits only, at most 9, for a version number. */
    private static final Pattern NUMBER_SEGMENT = Pattern.compile("[0-9]{1,9}");

    /** Maximum buffered creation body. */
    private static final int MAX_BODY_BYTES = 1_048_576;

    /** Only challenge type an agent may create. */
    private static final String ALLOWED_TYPE = "THEORETICAL";

    /** Rejection logged for audit; never logs bodies. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AgentRequestGuardFilter.class);

    /** Shared RFC 9457 response writer. */
    private final ProblemDetailsFactory problems;

    /** JSON parser configured by Spring Boot. */
    private final ObjectMapper objectMapper;

    /** Private API prefix. */
    private final String privatePath;

    /**
     * Creates the guard.
     *
     * @param problemFactory shared problem writer
     * @param mapper JSON parser
     * @param configuredPrivatePath private API prefix
     */
    public AgentRequestGuardFilter(ProblemDetailsFactory problemFactory, ObjectMapper mapper,
            @Value("${app.api.private-path}") String configuredPrivatePath) {
        super();
        this.problems = problemFactory;
        this.objectMapper = mapper;
        this.privatePath = configuredPrivatePath;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return request.getHeader(IdentityHeaders.AGENT_CLIENT_ID) == null;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String method = request.getMethod().toUpperCase(Locale.ROOT);
        String relative = path.startsWith(privatePath) ? path.substring(privatePath.length()) : null;
        AgentRoute route = relative == null ? null : matching(method, relative);
        if (route == null) {
            LOGGER.warn("AGENT_ROUTE_DENIED method={} path={} clientId={} userId={}", method, path,
                    clientId(request), userId());
            problems.write(response, request, HttpStatus.FORBIDDEN, "access-denied", "Access denied",
                    "This operation is not available to agent requests.");
            return;
        }
        if (GRADE_SUMMARY.equals(route.pattern()) && namesStudents(request)) {
            // A summary narrowed to a few students is their grade: an agent only reads the whole cohort.
            reject(request, response, HttpStatus.BAD_REQUEST,
                    List.of(error("student_ids", "agent.student_scope_not_allowed")));
            return;
        }
        if (!POST.equals(route.method())) {
            chain.doFilter(request, response);
            return;
        }
        guardCreation(request, response, chain);
    }

    private void guardCreation(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            reject(request, response, HttpStatus.PAYLOAD_TOO_LARGE,
                    List.of(error("body", "agent.body_too_large")));
            return;
        }
        List<Map<String, String>> errors = new ArrayList<>();
        String idempotencyKey = request.getHeader("Idempotency-Key");
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            errors.add(error("Idempotency-Key", "agent.idempotency_key_required"));
        }
        JsonNode json = parse(body);
        if (json == null || !json.isObject()) {
            errors.add(error("body", "agent.body_invalid"));
        } else {
            if (!json.path("auto_publish").isBoolean() || json.path("auto_publish").asBoolean()) {
                errors.add(error("auto_publish", "agent.auto_publish_must_be_false"));
            }
            if (!allowedType(json.get("type"))) {
                errors.add(error("type", "agent.type_not_allowed"));
            }
        }
        if (errors.isEmpty()) {
            chain.doFilter(new CachedBodyRequest(request, body), response);
            return;
        }
        reject(request, response, HttpStatus.BAD_REQUEST, errors);
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
            List<Map<String, String>> errors) throws IOException {
        LOGGER.warn("AGENT_REQUEST_REJECTED path={} status={} codes={} clientId={} userId={}",
                request.getRequestURI(), status.value(), errors.stream().map(e -> e.get("code")).toList(),
                clientId(request), userId());
        ProblemDetail problem = problems.create(status, "agent-request-rejected",
                "Agent request rejected", "The request is not allowed for an agent.", request,
                EngineErrorCode.BAD_REQUEST, Map.of());
        problem.setProperty(ProblemDetailsFactory.ERRORS, errors);
        problems.write(response, problem);
    }

    /**
     * Agent client id for the logs: the identity filter's context when filled, the raw header otherwise.
     *
     * @param request current request
     * @return the agent client id, possibly blank
     */
    private static String clientId(HttpServletRequest request) {
        return AgentContext.clientId().orElseGet(() -> request.getHeader(IdentityHeaders.AGENT_CLIENT_ID));
    }

    /**
     * Authenticated person id for the logs.
     *
     * @return the person id, or null when no person is authenticated yet
     */
    private static String userId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return GatewayPrincipal.person(authentication) ? authentication.getName() : null;
    }

    /**
     * Whether the query names students, in any spelling of the parameter, even with an empty value.
     *
     * @param request current request
     * @return true when a parameter name starts with {@code student} once case and separators are ignored
     */
    private static boolean namesStudents(HttpServletRequest request) {
        return request.getParameterMap().keySet().stream()
                .map(name -> name.toLowerCase(Locale.ROOT).replace("_", "").replace("-", ""))
                .anyMatch(name -> name.startsWith("student"));
    }

    private JsonNode parse(byte[] body) {
        if (body.length == 0) {
            return null;
        }
        try {
            return objectMapper.readTree(body);
        } catch (JacksonException unreadable) {
            return null;
        }
    }

    private static boolean allowedType(JsonNode type) {
        return type != null && type.isString()
                && ALLOWED_TYPE.equals(type.asString().trim().toUpperCase(Locale.ROOT));
    }

    private static Map<String, String> error(String field, String code) {
        Map<String, String> entry = new LinkedHashMap<>();
        entry.put("field", field);
        entry.put("code", code);
        return entry;
    }

    private static AgentRoute matching(String method, String relativePath) {
        for (AgentRoute route : ALLOWED_ROUTES) {
            if (route.method().equals(method) && route.matches(relativePath)) {
                return route;
            }
        }
        return null;
    }

    /**
     * One allowed method and path pattern.
     *
     * @param method HTTP method
     * @param pattern path under the private prefix; {@code {id}} matches exactly one canonical UUID segment
     */
    record AgentRoute(String method, String pattern) {

        boolean matches(String path) {
            String[] expected = pattern.split("/", -1);
            String[] actual = path.split("/", -1);
            if (expected.length != actual.length) {
                return false;
            }
            for (int i = 0; i < expected.length; i++) {
                if (!segmentMatches(expected[i], actual[i])) {
                    return false;
                }
            }
            return true;
        }

        private static boolean segmentMatches(String expected, String actual) {
            return switch (expected) {
                case "{id}" -> UUID_SEGMENT.matcher(actual).matches();
                case "{number}" -> NUMBER_SEGMENT.matcher(actual).matches();
                default -> expected.equals(actual);
            };
        }
    }

    /** Request wrapper that replays the bytes the guard already read. */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        /** Body bytes already read from the original request. */
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] bodyBytes) {
            super(request);
            this.body = bodyBytes.clone();
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream source = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return source.read();
                }

                @Override
                public boolean isFinished() {
                    return source.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener readListener) {
                    throw new UnsupportedOperationException("Asynchronous reads are not supported");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }
    }
}
