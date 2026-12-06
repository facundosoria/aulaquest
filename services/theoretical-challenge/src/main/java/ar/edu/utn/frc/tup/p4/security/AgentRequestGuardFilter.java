package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.controllers.ProblemBody;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Second wall for requests that the gateway marked as coming from an AI agent. The gateway strips any
 * client-sent {@code X-Agent-Client-Id} and sets it only from a signed agent token; {@link AgentContext}
 * carries it from {@code GatewayIdentityFilter}. The gateway allowlist is the real control; this filter
 * backs it up for what a route allowlist cannot see (the body) and denies every route outside the agent
 * surface with 403: points, restore, audience, sharing, copy, correction, grading and item edits among them.
 *
 * <p>The state of the challenge a content is composed on is checked in the composer (it needs the Engine and
 * runs on every composition, restores included), not here.</p>
 *
 * <p>A request that omits the header is treated as a human one and passes through unchanged. That is only
 * safe while the gateway is the single ingress of this service: a caller reaching the service directly can
 * omit the header.</p>
 */
@Slf4j
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor"})
public final class AgentRequestGuardFilter extends OncePerRequestFilter {

    /** HTTP method of the reads. */
    private static final String GET = "GET";

    /** HTTP method of the draft creations. */
    private static final String POST = "POST";

    /** HTTP method of the quiz-draft save. */
    private static final String PUT = "PUT";

    /** Route of the quiz draft of a cohort. */
    private static final String QUIZ_DRAFT = "/courses/{uuid}/quiz-draft";

    /** Route that composes a content on a challenge. */
    private static final String CONTENTS = "/contents";

    /** Header that makes a composition replay its first answer instead of composing again. */
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    /** Route that creates a bank item. */
    private static final String ITEMS = "/items";

    /** Agent routes under the private prefix; {@code {uuid}} matches a canonical UUID, {@code {long}} digits. */
    private static final List<AgentRoute> ALLOWED_ROUTES = List.of(
            new AgentRoute(GET, QUIZ_DRAFT),
            new AgentRoute(GET, "/courses/{uuid}/summary"),
            new AgentRoute(PUT, QUIZ_DRAFT),
            new AgentRoute(GET, ITEMS),
            new AgentRoute(GET, "/items/{long}"),
            new AgentRoute(POST, ITEMS),
            new AgentRoute(GET, "/item-categories"),
            new AgentRoute(GET, CONTENTS),
            new AgentRoute(GET, "/contents/by-challenge/{uuid}"),
            new AgentRoute(GET, "/contents/{uuid}/teacher-view"),
            new AgentRoute(POST, CONTENTS));

    /** Canonical textual UUID. */
    private static final Pattern UUID_SEGMENT =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Digits only, at most 18, so it always fits a long. */
    private static final Pattern LONG_SEGMENT = Pattern.compile("[0-9]{1,18}");

    /** Type URI of a rejected agent request. */
    private static final String REJECTED_TYPE = "https://tpi.utn.frc/errors/agent-request-rejected";

    /** Maximum buffered body. */
    private static final int MAX_BODY_BYTES = 1_048_576;

    /** Serializes error bodies. */
    private final JsonMapper mapper;

    /** Application clock. */
    private final Clock clock;

    /** Private API prefix. */
    private final String privatePath;

    /**
     * Creates the guard.
     *
     * @param jsonMapper JSON parser and writer
     * @param appClock application clock
     * @param configuredPrivatePath private API prefix
     */
    public AgentRequestGuardFilter(final JsonMapper jsonMapper, final Clock appClock,
                                   @Value("${app.api.private-path}") final String configuredPrivatePath) {
        super();
        this.mapper = jsonMapper;
        this.clock = appClock;
        this.privatePath = configuredPrivatePath;
    }

    /**
     * Skips only human requests. The header is read here as well as through {@link AgentContext}: the context is
     * filled by {@code GatewayIdentityFilter} inside the security chain, so depending on it alone would let an agent
     * request through (fail open) if this filter ever ran before that chain.
     *
     * @param request the current request
     * @return true when neither the context nor the header marks the request as an agent one
     */
    @Override
    protected boolean shouldNotFilter(@NonNull final HttpServletRequest request) {
        return !AgentContext.isAgent() && request.getHeader(IdentityHeaders.AGENT_CLIENT_ID) == null;
    }

    @Override
    protected void doFilterInternal(@NonNull final HttpServletRequest request,
                                    @NonNull final HttpServletResponse response,
                                    @NonNull final FilterChain chain) throws ServletException, IOException {
        final String path = request.getRequestURI().substring(request.getContextPath().length());
        final String method = request.getMethod().toUpperCase(Locale.ROOT);
        final String relative = path.startsWith(privatePath) ? path.substring(privatePath.length()) : null;
        final AgentRoute route = relative == null ? null : matching(method, relative);
        if (route == null) {
            log.warn("AGENT_ROUTE_DENIED method={} path={}", method, path);
            write(response, HttpStatus.FORBIDDEN, TheoryErrorCode.FORBIDDEN,
                    "Esta operacion no esta disponible para un agente", List.of(), null);
            return;
        }
        if (!POST.equals(route.method())) {
            chain.doFilter(request, response);
            return;
        }
        final byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        final JsonNode json = parse(body);
        FieldErrorApi error = json == null || !json.isObject() ? error("body", "agent.body_invalid")
                : recalculationError(json);
        // An agent always composes with an Idempotency-Key, so a resent composition answers the first one
        // instead of storing another version of the quiz.
        if (error == null && CONTENTS.equals(route.pattern()) && blank(request.getHeader(IDEMPOTENCY_KEY))) {
            error = error(IDEMPOTENCY_KEY, "agent.idempotency_key_required");
        }
        if (error != null) {
            log.warn("AGENT_REQUEST_REJECTED path={} code={}", path, error.code());
            write(response, HttpStatus.BAD_REQUEST, TheoryErrorCode.VALIDATION_ERROR,
                    "El pedido no esta permitido para un agente", List.of(error), REJECTED_TYPE);
            return;
        }
        chain.doFilter(new CachedBodyRequest(request, body), response);
    }

    private static FieldErrorApi recalculationError(final JsonNode json) {
        final JsonNode flag = json.get("recalculation_confirmed");
        final boolean unsafe = flag != null && !flag.isNull() && !(flag.isBoolean() && !flag.asBoolean());
        return unsafe ? error("recalculation_confirmed", "agent.recalculation_not_allowed") : null;
    }

    private static boolean blank(final String value) {
        return value == null || value.isBlank();
    }

    private JsonNode parse(final byte[] body) {
        if (body.length == 0 || body.length > MAX_BODY_BYTES) {
            return null;
        }
        try {
            return mapper.readTree(body);
        } catch (JacksonException unreadable) {
            return null;
        }
    }

    private static FieldErrorApi error(final String field, final String code) {
        return new FieldErrorApi(field, code, Map.of());
    }

    private static AgentRoute matching(final String method, final String relativePath) {
        for (final AgentRoute route : ALLOWED_ROUTES) {
            if (route.method().equals(method) && route.matches(relativePath)) {
                return route;
            }
        }
        return null;
    }

    private void write(final HttpServletResponse response, final HttpStatus status, final TheoryErrorCode code,
                       final String message, final List<FieldErrorApi> errors, final String type)
            throws IOException {
        final ErrorApi body = type == null
                ? ProblemBody.of(clock.instant(), status, code, message, Map.of(), errors)
                : ProblemBody.of(clock.instant(), status, code, message, Map.of(), errors, type);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write(mapper.writeValueAsString(body));
    }

    /**
     * One allowed method and path pattern.
     *
     * @param method HTTP method
     * @param pattern path under the private prefix
     */
    private record AgentRoute(String method, String pattern) {

        boolean matches(final String path) {
            final String[] expected = pattern.split("/", -1);
            final String[] actual = path.split("/", -1);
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

        private static boolean segmentMatches(final String expected, final String actual) {
            return switch (expected) {
                case "{uuid}" -> UUID_SEGMENT.matcher(actual).matches();
                case "{long}" -> LONG_SEGMENT.matcher(actual).matches();
                default -> expected.equals(actual);
            };
        }
    }

    /** Request wrapper that replays the bytes the guard already read. */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        /** Body bytes already read from the original request. */
        private final byte[] body;

        CachedBodyRequest(final HttpServletRequest request, final byte[] bodyBytes) {
            super(request);
            this.body = bodyBytes.clone();
        }

        @Override
        public ServletInputStream getInputStream() {
            final ByteArrayInputStream source = new ByteArrayInputStream(body);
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
                public void setReadListener(final ReadListener readListener) {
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
