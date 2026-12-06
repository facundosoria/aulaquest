package ar.edu.utn.frc.tup.p4.configs.filters;

import ar.edu.utn.frc.tup.p4.configs.AgentGuardProperties;
import ar.edu.utn.frc.tup.p4.configs.ErrorApiFactory;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Second wall for requests that the Gateway marked as coming from an AI agent
 * acting for a professor. The Gateway strips any client-sent
 * {@code X-Agent-Client-Id} and sets it only from a signed agent token, so its
 * presence identifies an agent request. The Gateway agent allowlist is the
 * real control; this filter backs it up with what a route allowlist cannot
 * see, the same way the guards of Cursos, Motor and Teoría do:
 *
 * <ul>
 *   <li>a closed list of routes: reads of the cohort's offers, chests, goals
 *       and auction drafts, the base templates, and the creation of an offer,
 *       a chest, a goal or an auction draft. Publishing, activating, editing,
 *       deleting, buying, bidding and the bank are all denied;</li>
 *   <li>the caller must teach the cohort in Cursos (as {@code PROFESSOR}, with
 *       write access for a creation). Another professor's cohort is answered
 *       404, so the guard is not an existence oracle, and an unavailable
 *       Cursos is a 503 (fail closed);</li>
 *   <li>the body rules of {@link AgentDraftRules}: drafts only, no AI credits
 *       or coin boosts, and the money limits of {@link AgentGuardProperties}.
 *       The checked body, with the safe values filled in, is what the service
 *       receives.</li>
 * </ul>
 *
 * <p>A request without the header is a human one and passes unchanged. That
 * is only safe while the Gateway is the single ingress of this service. The
 * header is read from the request itself, so the guard does not depend on its
 * position relative to {@code GatewayIdentityFilter}; a present but blank
 * header marks an agent request (fail closed). The Gateway allowlist
 * enforces {@code agent.read} versus {@code agent.draft} per route; as a second wall, the four creations also
 * require {@code agent.draft} in {@code X-Agent-Scopes} (403 {@code agent.scope_missing}) and a JSON body
 * (415 {@code agent.content_type_unsupported}).</p>
 */
@Slf4j
@Component
@SuppressWarnings("PMD.CommentSize")
public class AgentRequestGuardFilter extends OncePerRequestFilter {

    /** Header the Gateway sets only from a signed agent token. */
    public static final String AGENT_CLIENT_ID = "X-Agent-Client-Id";

    /** Header with the scopes of the signed agent token, set by the Gateway next to the client id. */
    public static final String AGENT_SCOPES = "X-Agent-Scopes";

    /** Scope an agent needs to create a draft. */
    public static final String DRAFT_SCOPE = "agent.draft";

    /** Detail of a route outside the agent surface. */
    static final String DENIED_DETAIL = "This operation is not available to agent requests.";

    /** Type slug of a refused agent request. */
    private static final String REJECTED_TYPE = "agent-request-rejected";

    /** Detail of a refused agent request. */
    private static final String REJECTED_DETAIL = "The request is not allowed for an agent.";

    /** Separators of the scope list: the header is comma separated, a token claim space separated. */
    private static final Pattern SCOPE_SEPARATOR = Pattern.compile("[,\\s]+");

    /** Seconds a client should wait after Cursos gave no decision. */
    private static final String RETRY_AFTER_SECONDS = "5";

    /** HTTP method of the reads. */
    private static final String GET = "GET";

    /** HTTP method of the draft creations. */
    private static final String POST = "POST";

    /** Cohort segment of the routes; matches one canonical UUID. */
    private static final String COURSE = "{course}";

    /** Prefix of the routes of one cohort. */
    private static final String COHORT_ROUTES = "/courses/" + COURSE;

    /** Agent routes: method, path under the private prefix, and the draft a creation makes. */
    static final List<AgentRoute> ALLOWED_ROUTES = List.of(
            new AgentRoute(GET, "/templates", null),
            new AgentRoute(GET, COHORT_ROUTES + "/catalog/manage", null),
            new AgentRoute(GET, COHORT_ROUTES + "/chests", null),
            new AgentRoute(GET, COHORT_ROUTES + "/goals", null),
            new AgentRoute(GET, COHORT_ROUTES + "/auctions/drafts", null),
            new AgentRoute(POST, COHORT_ROUTES + "/catalog/manage", AgentDraftRules.DraftKind.OFFER),
            new AgentRoute(POST, COHORT_ROUTES + "/chests", AgentDraftRules.DraftKind.CHEST),
            new AgentRoute(POST, COHORT_ROUTES + "/goals", AgentDraftRules.DraftKind.GOAL),
            new AgentRoute(POST, COHORT_ROUTES + "/auctions/drafts", AgentDraftRules.DraftKind.AUCTION));

    /** Canonical textual UUID; any other cohort id is outside the agent surface. */
    private static final Pattern UUID_SEGMENT =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Parser that refuses duplicate keys, so the guard and the service always read the same body. */
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    /** Body rules of the drafts. */
    private final AgentDraftRules rules;

    /** Membership of the caller in the cohort, answered by Cursos. */
    private final CourseMembershipService memberships;

    /** Limits of the agent drafts. */
    private final AgentGuardProperties limits;

    /** Private API prefix. */
    private final String privatePath;

    /**
     * Creates the guard.
     *
     * @param draftRules body rules of the drafts
     * @param membershipService membership of the caller in the cohort
     * @param properties limits of the agent drafts
     * @param configuredPrivatePath private API prefix
     */
    public AgentRequestGuardFilter(AgentDraftRules draftRules, CourseMembershipService membershipService,
                                   AgentGuardProperties properties,
                                   @Value("${app.api.private-path:/api/market}") String configuredPrivatePath) {
        super();
        this.rules = draftRules;
        this.memberships = membershipService;
        this.limits = properties;
        this.privatePath = configuredPrivatePath;
    }

    /**
     * Skips only human requests: those without the agent header.
     *
     * @param request current request
     * @return {@code true} when the request carries no agent header
     */
    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return request.getHeader(AGENT_CLIENT_ID) == null;
    }

    /**
     * Applies the agent surface to an agent request.
     *
     * @param request current request
     * @param response current response
     * @param chain the rest of the chain
     * @throws ServletException in case of servlet errors
     * @throws IOException in case of I/O errors
     */
    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
                                    @NonNull FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String method = request.getMethod().toUpperCase(Locale.ROOT);
        String relative = path.startsWith(privatePath) ? path.substring(privatePath.length()) : null;
        RouteMatch match = relative == null ? null : matching(method, relative);
        if (match == null) {
            log.warn("AGENT_ROUTE_DENIED method={} path={} clientId={}", method, path, request.getHeader(AGENT_CLIENT_ID));
            write(request, response, HttpStatus.FORBIDDEN, "access-denied", MarketErrorCode.FORBIDDEN, DENIED_DETAIL,
                    List.of());
            return;
        }
        if (match.route().draft() != null && !grantedScopes(request).contains(DRAFT_SCOPE)) {
            reject(request, response, HttpStatus.FORBIDDEN, MarketErrorCode.FORBIDDEN,
                    List.of(new AgentRejection(AGENT_SCOPES, AgentRejection.SCOPE_MISSING)));
            return;
        }
        if (match.courseId() != null && !member(request, response, match)) {
            return;
        }
        if (match.route().draft() == null) {
            chain.doFilter(request, response);
            return;
        }
        guardDraft(request, response, chain, match);
    }

    private static Set<String> grantedScopes(HttpServletRequest request) {
        String header = request.getHeader(AGENT_SCOPES);
        if (header == null || header.isBlank()) {
            return Set.of();
        }
        return Set.of(SCOPE_SEPARATOR.split(header.trim()));
    }

    private static boolean isUtf8Json(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            MediaType parsed = MediaType.parseMediaType(contentType);
            return MediaType.APPLICATION_JSON.equalsTypeAndSubtype(parsed)
                    && (parsed.getCharset() == null || StandardCharsets.UTF_8.equals(parsed.getCharset()));
        } catch (InvalidMediaTypeException invalid) {
            return false;
        }
    }

    private boolean member(HttpServletRequest request, HttpServletResponse response, RouteMatch match)
            throws IOException {
        CourseAccessLevel level = match.route().draft() == null ? CourseAccessLevel.READ : CourseAccessLevel.WRITE;
        try {
            memberships.requireProfessor(match.courseId(), request.getHeader(IdentityHeaders.USER_ID), level);
            return true;
        } catch (ProfessorReadOnlyException readOnly) {
            reject(request, response, HttpStatus.FORBIDDEN, MarketErrorCode.MARKET_PROFESSOR_READ_ONLY,
                    List.of(new AgentRejection("course_id", AgentRejection.COHORT_READ_ONLY)));
        } catch (CourseServiceUnavailableException unavailable) {
            response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
            reject(request, response, HttpStatus.SERVICE_UNAVAILABLE, MarketErrorCode.SERVICE_UNAVAILABLE,
                    List.of(new AgentRejection("course_id", AgentRejection.MEMBERSHIP_UNAVAILABLE)));
        } catch (ProfessorNotAssignedToCourseException notTeaching) {
            // A cohort the caller does not teach is answered as absent, never as forbidden.
            reject(request, response, HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_PROFESSOR_NOT_ASSIGNED,
                    List.of(new AgentRejection("course_id", AgentRejection.COHORT_NOT_FOUND)));
        }
        return false;
    }

    private void guardDraft(HttpServletRequest request, HttpServletResponse response, FilterChain chain,
                            RouteMatch match) throws ServletException, IOException {
        if (!isUtf8Json(request.getContentType())) {
            reject(request, response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, MarketErrorCode.VALIDATION_ERROR,
                    List.of(new AgentRejection("Content-Type", AgentRejection.CONTENT_TYPE_UNSUPPORTED)));
            return;
        }
        UUID organization = organizationOf(request);
        if (organization == null) {
            reject(request, response, HttpStatus.FORBIDDEN, MarketErrorCode.FORBIDDEN,
                    List.of(new AgentRejection("X-Organization-Id", AgentRejection.ORGANIZATION_REQUIRED)));
            return;
        }
        byte[] body = request.getInputStream().readNBytes(limits.getMaxBodyBytes() + 1);
        if (body.length > limits.getMaxBodyBytes()) {
            reject(request, response, HttpStatus.PAYLOAD_TOO_LARGE, MarketErrorCode.VALIDATION_ERROR,
                    List.of(new AgentRejection("body", AgentRejection.BODY_TOO_LARGE)));
            return;
        }
        JsonNode json = parse(body);
        if (!(json instanceof ObjectNode object)) {
            reject(request, response, HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_ERROR,
                    List.of(new AgentRejection("body", AgentRejection.BODY_INVALID)));
            return;
        }
        List<AgentRejection> rejections = rules.check(match.route().draft(), object, organization, match.courseId());
        if (!rejections.isEmpty()) {
            reject(request, response, HttpStatus.BAD_REQUEST, MarketErrorCode.VALIDATION_ERROR, rejections);
            return;
        }
        chain.doFilter(new CachedBodyRequest(request, MAPPER.writeValueAsBytes(object)), response);
    }

    private static UUID organizationOf(HttpServletRequest request) {
        String header = request.getHeader(IdentityHeaders.ORGANIZATION_ID);
        if (header == null || !UUID_SEGMENT.matcher(header.trim()).matches()) {
            return null;
        }
        return UUID.fromString(header.trim());
    }

    private static JsonNode parse(byte[] body) {
        if (body.length == 0) {
            return null;
        }
        try {
            return MAPPER.readTree(body);
        } catch (JacksonException unreadable) {
            return null;
        }
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                        MarketErrorCode code, List<AgentRejection> rejections) throws IOException {
        log.warn("AGENT_REQUEST_REJECTED path={} status={} codes={} clientId={}", request.getRequestURI(),
                status.value(), rejections.stream().map(AgentRejection::code).toList(),
                request.getHeader(AGENT_CLIENT_ID));
        write(request, response, status, REJECTED_TYPE, code, REJECTED_DETAIL, rejections);
    }

    private static void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                              String typeSlug, MarketErrorCode code, String detail, List<AgentRejection> rejections)
            throws IOException {
        ErrorApi problem = ErrorApiFactory.build(typeSlug, status, code, Map.of(), detail, request);
        ObjectNode body = MAPPER.valueToTree(problem);
        ArrayNode errors = body.putArray("errors");
        for (AgentRejection rejection : rejections) {
            errors.addObject().put("field", rejection.field()).put("code", rejection.code())
                    .put("message", REJECTED_DETAIL);
        }
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(ErrorApiFactory.PROBLEM_JSON_MEDIA_TYPE.toString());
        response.getWriter().write(MAPPER.writeValueAsString(body));
    }

    private static RouteMatch matching(String method, String relativePath) {
        for (AgentRoute route : ALLOWED_ROUTES) {
            if (route.method().equals(method)) {
                RouteMatch match = route.match(relativePath);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }

    /**
     * One allowed method and path pattern.
     *
     * @param method HTTP method
     * @param pattern path under the private prefix; {@code {course}} matches one canonical UUID
     * @param draft what a creation on this route makes, or {@code null} for a read
     */
    record AgentRoute(String method, String pattern, AgentDraftRules.DraftKind draft) {

        RouteMatch match(String path) {
            String[] expected = pattern.split("/", -1);
            String[] actual = path.split("/", -1);
            if (expected.length != actual.length) {
                return null;
            }
            String course = null;
            for (int i = 0; i < expected.length; i++) {
                if (COURSE.equals(expected[i])) {
                    if (!UUID_SEGMENT.matcher(actual[i]).matches()) {
                        return null;
                    }
                    course = actual[i];
                } else if (!expected[i].equals(actual[i])) {
                    return null;
                }
            }
            return new RouteMatch(this, course);
        }
    }

    /**
     * A matched route and the cohort of its path.
     *
     * @param route the matched route
     * @param courseId the cohort of the path, or {@code null} for a route without one
     */
    record RouteMatch(AgentRoute route, String courseId) {
    }

    /** Request wrapper that replays the checked body. */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        /** Body bytes the service receives. */
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] bodyBytes) {
            super(request);
            this.body = bodyBytes.clone();
        }

        @Override
        public int getContentLength() {
            return body.length;
        }

        @Override
        public long getContentLengthLong() {
            return body.length;
        }

        @Override
        public String getHeader(String name) {
            return HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(name) ? String.valueOf(body.length)
                    : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(name)
                    ? Collections.enumeration(List.of(String.valueOf(body.length))) : super.getHeaders(name);
        }

        @Override
        public int getIntHeader(String name) {
            return HttpHeaders.CONTENT_LENGTH.equalsIgnoreCase(name) ? body.length : super.getIntHeader(name);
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
                public int read(byte[] buffer, int offset, int length) {
                    return source.read(buffer, offset, length);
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
