package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.controllers.ErrorTypes;
import ar.edu.utn.frc.tup.p4.controllers.ProblemResponses;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortProfessorRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCohortRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseSectionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Second wall for requests that the gateway marked as coming from an AI agent. The gateway strips any
 * client-sent {@code X-Agent-Client-Id} and sets it only from a signed agent token. The guard reads that
 * header itself as well as {@link AgentContext}, so it does not depend on running after
 * {@code GatewayAuthenticationFilter}. The gateway allowlist is the real control; this filter backs it up for
 * what a route allowlist cannot see (the body, the state of the target section) and denies every route
 * outside the agent surface with 403.
 *
 * <p>A request that omits the header is treated as a human one and passes through unchanged. That is
 * only safe while the gateway is the single ingress of this service: a caller reaching the service
 * directly can omit the header.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.TooManyMethods"})
public final class AgentRequestGuardFilter extends OncePerRequestFilter {

    /** HTTP method of the reads. */
    private static final String GET = "GET";

    /** HTTP method of the draft writes. */
    private static final String POST = "POST";

    /** Cohort collection route. */
    private static final String COHORTS = "/course-cohorts";

    /** Section creation route of a cohort. */
    private static final String SECTIONS = "/course-cohorts/{id}/sections";

    /** Single-cohort read route. */
    private static final String COHORT_READ = "/course-cohorts/{id}";

    /** Counters of one cohort for its dashboard: no names and no dates of a person. */
    private static final String COHORT_SUMMARY = "/course-cohorts/{id}/summary";

    /**
     * Students of a cohort, as display name and enrollment status only. It is the one agent route that names
     * people, so it checks the read scope here as well and takes no query parameter at all.
     */
    private static final String COHORT_ROSTER = "/course-cohorts/{id}/roster";

    /** Scope an agent token must carry to read the students of a cohort: the same read scope as every agent read. */
    static final String READ_SCOPE = "agent.read";

    /** Separator of the scopes header: the gateway joins with commas, spaces are tolerated as well. */
    private static final Pattern SCOPE_SEPARATOR = Pattern.compile("[\\s,]+");

    /** Clone of a cohort into a new DRAFT one. */
    private static final String CLONE = "/course-cohorts/{id}/clone";

    /** Code of a read of a cohort the caller does not teach (or that does not exist). */
    private static final String COHORT_NOT_TAUGHT = "agent.cohort_not_taught";

    /** Course import collection route: create, dry run and list. */
    private static final String IMPORTS = "/course-imports";

    /** Member of an import response that carries the document; always null for an agent. */
    private static final String DOCUMENT = "payload";

    /** Single course import read route. */
    private static final String IMPORT_READ = "/course-imports/{id}";

    /** Content creation route of a cohort. */
    private static final String CONTENTS = "/course-cohorts/{id}/contents";

    /** Agent routes: method and path under the private prefix; {@code {id}} matches one canonical UUID segment. */
    private static final List<AgentRoute> ALLOWED_ROUTES = List.of(
            new AgentRoute(GET, "/institution"),
            new AgentRoute(GET, "/course-base/institution/{id}"),
            new AgentRoute(GET, "/course-base/{id}"),
            new AgentRoute(GET, "/course-base/{id}/course-cohorts"),
            new AgentRoute(GET, "/course-cohorts/me"),
            new AgentRoute(GET, COHORT_READ),
            new AgentRoute(GET, COHORT_SUMMARY),
            new AgentRoute(GET, COHORT_ROSTER),
            new AgentRoute(GET, SECTIONS),
            new AgentRoute(GET, "/course-sections/{id}"),
            new AgentRoute(GET, "/course-sections/{id}/settings"),
            new AgentRoute(GET, CONTENTS),
            new AgentRoute(POST, COHORTS),
            new AgentRoute(POST, CLONE),
            new AgentRoute(POST, SECTIONS),
            new AgentRoute(POST, CONTENTS),
            new AgentRoute(POST, IMPORTS),
            new AgentRoute(GET, IMPORTS),
            new AgentRoute(GET, IMPORT_READ));

    /** Routes on one cohort that an agent may use only on a cohort it teaches. */
    private static final Set<String> TAUGHT_COHORT_ROUTES = Set.of(COHORT_READ, COHORT_SUMMARY, COHORT_ROSTER,
            CLONE);

    /** Content types an agent may create: external references only. */
    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of("LINK", "VIDEO_EXTERNAL");

    /** Cohort professor list property. */
    private static final String PROFESSORS = "professors";

    /** Cohort list fields that must be empty for an agent. */
    private static final List<String> COHORT_LIST_FIELDS = List.of(PROFESSORS, "professor_ids");

    /** Cohort scalar fields an agent may not send at all. */
    private static final List<String> COHORT_FORBIDDEN_FIELDS = List.of("organization", "git_organization");

    /** Content fields that carry files, repositories or copies and are never allowed for an agent. */
    private static final List<String> CONTENT_FORBIDDEN_FIELDS = List.of(
            "repository_token", "repository_selection", "source_content_id", "file_name", "content_type", "size",
            "include_paths", "exclude_paths");

    /** Clone flag that would copy the professors of the origin cohort into the clone. */
    private static final String INHERIT_PROFESSORS = "inherit_professors";

    /** Field names reused by several rules. */
    private static final String PROFESSOR_ID = "professor_id";

    /** Audit event for rejected agent requests. */
    private static final String REJECTED_LOG = "AGENT_REQUEST_REJECTED path={} codes={}";

    /** Cohort field that would request the AI assistant. */
    private static final String AI_ENABLED = "ai_enabled";

    /** The only cohort visibility an agent may request. */
    private static final String PRIVATE = "PRIVATE";

    /** Section field of a content request. */
    private static final String COURSE_SECTION_ID = "course_section_id";

    /** Member of the problem body and of its error entries. */
    private static final String CODE = "code";

    /** Code of a field that is not allowed. */
    private static final String FIELD_NOT_ALLOWED = "agent.field_not_allowed";

    /** Canonical textual UUID; a literal such as {@code me} or a smuggled character never matches. */
    private static final Pattern UUID_SEGMENT =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** Maximum buffered body. */
    private static final int MAX_BODY_BYTES = 1_048_576;

    /** Rejections are logged for audit; bodies never are. */
    private static final Logger LOGGER = LoggerFactory.getLogger(AgentRequestGuardFilter.class);

    /** JSON parser and writer. */
    private final ObjectMapper objectMapper;

    /** Sections, to check that the target of a content is hidden and belongs to the cohort. */
    private final CourseSectionRepository sections;

    /** Cohorts, to check that agents only write into DRAFT cohorts. */
    private final CourseCohortRepository cohorts;

    /** Cohort staff, to check that agents only read cohorts they teach. */
    private final CourseCohortProfessorRepository professors;

    /** Private API prefix. */
    private final String privatePath;

    /**
     * Creates the guard.
     *
     * @param mapper JSON parser and writer
     * @param sectionRepository section lookups
     * @param cohortRepository cohort lookups
     * @param professorRepository cohort staff lookups
     * @param configuredPrivatePath private API prefix
     */
    public AgentRequestGuardFilter(ObjectMapper mapper, CourseSectionRepository sectionRepository,
            CourseCohortRepository cohortRepository, CourseCohortProfessorRepository professorRepository,
            @Value("${app.api.private-path}") String configuredPrivatePath) {
        super();
        this.objectMapper = mapper;
        this.sections = sectionRepository;
        this.cohorts = cohortRepository;
        this.professors = professorRepository;
        this.privatePath = configuredPrivatePath;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        // Read the header itself: if this filter ever ran before GatewayAuthenticationFilter fills
        // AgentContext, an agent request must still be guarded (fail closed), not passed as human.
        return request.getHeader(IdentityHeaders.AGENT_CLIENT_ID) == null && !AgentContext.isAgent();
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String method = request.getMethod().toUpperCase(Locale.ROOT);
        String relative = path.startsWith(privatePath) ? path.substring(privatePath.length()) : null;
        AgentRoute route = relative == null ? null : matching(method, relative);
        if (route == null) {
            rejectUnknownRoute(request, response, path, method);
            return;
        }
        if (!authorizeRoute(route, path, request, response)) {
            return;
        }
        if (GET.equals(route.method())) {
            chain.doFilter(request, response);
            return;
        }
        processWriteRequest(route, path, request, response, chain);
    }

    private void rejectUnknownRoute(HttpServletRequest request, HttpServletResponse response,
                                    String path, String method) throws IOException {
        LOGGER.warn("AGENT_ROUTE_DENIED method={} path={}", method, path);
        reject(request, response, HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                "This operation is not available to agent requests.", List.of());
    }

    private boolean authorizeRoute(AgentRoute route, String path, HttpServletRequest request,
                                   HttpServletResponse response) throws IOException {
        if (COHORT_ROSTER.equals(route.pattern()) && !hasScope(request, READ_SCOPE)) {
            List<Map<String, Object>> errors = List.of(error("scope", "agent.scope_missing"));
            LOGGER.warn(REJECTED_LOG, path, errors.stream().map(entry -> entry.get(CODE)).toList());
            reject(request, response, HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                    "The agent token was not granted read access.", errors);
            return false;
        }
        if (TAUGHT_COHORT_ROUTES.contains(route.pattern()) && !teachesCohortOf(path, request)) {
            List<Map<String, Object>> errors = List.of(error("course_cohort_id", COHORT_NOT_TAUGHT));
            LOGGER.warn(REJECTED_LOG, path, errors.stream().map(entry -> entry.get(CODE)).toList());
            reject(request, response, HttpStatus.FORBIDDEN, ErrorTypes.ACCESS_DENIED,
                    "Agents may only read or clone cohorts they teach.", errors);
            return false;
        }
        if (COHORT_ROSTER.equals(route.pattern()) && hasQuery(request)) {
            List<Map<String, Object>> errors = List.of(error("query", FIELD_NOT_ALLOWED));
            LOGGER.warn(REJECTED_LOG, path, errors.stream().map(entry -> entry.get(CODE)).toList());
            reject(request, response, HttpStatus.BAD_REQUEST, ErrorTypes.AGENT_REQUEST_REJECTED,
                    "The request is not allowed for an agent.", errors);
            return false;
        }
        return true;
    }

    private void processWriteRequest(AgentRoute route, String path, HttpServletRequest request,
                                     HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        JsonNode json = parse(body);
        List<Map<String, Object>> errors = new ArrayList<>();
        if (json == null || !json.isObject()) {
            errors.add(error("body", "agent.body_invalid"));
        } else {
            errors.addAll(bodyErrors(route.pattern(), json, request));
        }
        if (!errors.isEmpty()) {
            LOGGER.warn(REJECTED_LOG, path, errors.stream().map(error -> error.get(CODE)).toList());
            reject(request, response, HttpStatus.BAD_REQUEST, ErrorTypes.AGENT_REQUEST_REJECTED,
                    "The request is not allowed for an agent.", errors);
            return;
        }
        List<Map<String, Object>> conflicts = stateConflicts(route.pattern(), path, json);
        if (!conflicts.isEmpty()) {
            LOGGER.warn(REJECTED_LOG, path, conflicts.stream().map(error -> error.get(CODE)).toList());
            reject(request, response, HttpStatus.CONFLICT, ErrorTypes.AGENT_REQUEST_REJECTED,
                    "Agents may only write into a DRAFT cohort and, for content, a hidden section of it.",
                    conflicts);
            return;
        }
        // The import rules normalise omitted visibility flags: forward the rewritten document.
        byte[] forwarded = IMPORTS.equals(route.pattern()) ? objectMapper.writeValueAsBytes(json) : body;
        chain.doFilter(new CachedBodyRequest(request, forwarded), response);
    }

    private List<Map<String, Object>> bodyErrors(String pattern, JsonNode json, HttpServletRequest request) {
        return switch (pattern) {
            case COHORTS -> cohortErrors(json, request.getHeader(IdentityHeaders.USER_ID));
            case SECTIONS -> sectionErrors(json);
            case IMPORTS -> AgentCourseImportRules.check(json);
            case CLONE -> cloneErrors(json);
            default -> contentErrors(json);
        };
    }

    private List<Map<String, Object>> cohortErrors(JsonNode json, String callerId) {
        List<Map<String, Object>> errors = new ArrayList<>();
        for (String field : COHORT_LIST_FIELDS) {
            if (present(json.get(field)) && !json.get(field).isEmpty()) {
                errors.add(error(field, FIELD_NOT_ALLOWED));
            }
        }
        JsonNode professorId = json.get(PROFESSOR_ID);
        if (present(professorId) && !sameUser(professorId, callerId)) {
            errors.add(error(PROFESSOR_ID, FIELD_NOT_ALLOWED));
        }
        for (String field : COHORT_FORBIDDEN_FIELDS) {
            if (present(json.get(field))) {
                errors.add(error(field, FIELD_NOT_ALLOWED));
            }
        }
        if (aiRequested(json.get(AI_ENABLED))) {
            errors.add(error(AI_ENABLED, FIELD_NOT_ALLOWED));
        }
        errors.addAll(settingsErrors(json));
        return errors;
    }

    // The clone keeps the course base, and so the institution, of the origin: an agent may not name one.
    // The Git organization stays open and goes through the normal clone flow.
    private List<Map<String, Object>> cloneErrors(JsonNode json) {
        List<Map<String, Object>> errors = new ArrayList<>();
        JsonNode inherit = json.get(INHERIT_PROFESSORS);
        if (inherit == null || !inherit.isBoolean() || inherit.asBoolean()) {
            errors.add(error(INHERIT_PROFESSORS, "agent.inherit_professors_must_be_false"));
        }
        JsonNode listed = json.get(PROFESSORS);
        if (present(listed) && !(listed.isArray() && listed.isEmpty())) {
            errors.add(error(PROFESSORS, FIELD_NOT_ALLOWED));
        }
        if (present(json.get("organization"))) {
            errors.add(error("organization", FIELD_NOT_ALLOWED));
        }
        errors.addAll(settingsErrors(json));
        return errors;
    }

    private static boolean aiRequested(JsonNode value) {
        return present(value) && !(value.isBoolean() && !value.asBoolean());
    }

    private List<Map<String, Object>> settingsErrors(JsonNode json) {
        List<Map<String, Object>> errors = new ArrayList<>();
        JsonNode settingsProfessors = json.path("settings").path("professors");
        if (present(settingsProfessors) && !settingsProfessors.isMissingNode()
                && !(settingsProfessors.isContainerNode() && settingsProfessors.isEmpty())) {
            errors.add(error("settings.professors", FIELD_NOT_ALLOWED));
        }
        // Agent cohorts stay private, as the agent import already forces.
        JsonNode visibility = json.path("settings").path("visibility");
        if (present(visibility) && !visibility.isMissingNode()
                && !(visibility.isTextual() && PRIVATE.equals(visibility.asText()))) {
            errors.add(error("settings.visibility", FIELD_NOT_ALLOWED));
        }
        return errors;
    }

    private List<Map<String, Object>> sectionErrors(JsonNode json) {
        List<Map<String, Object>> errors = new ArrayList<>();
        JsonNode visible = json.get("is_visible");
        if (present(visible) && !(visible.isBoolean() && !visible.asBoolean())) {
            errors.add(error("is_visible", "agent.section_must_be_hidden"));
        }
        JsonNode html = json.path("settings").path("content").path("html");
        boolean empty = html.isMissingNode() || html.isNull() || html.isTextual() && html.asText().isBlank();
        if (!empty) {
            errors.add(error("settings.content.html", FIELD_NOT_ALLOWED));
        }
        return errors;
    }

    private List<Map<String, Object>> contentErrors(JsonNode json) {
        List<Map<String, Object>> errors = new ArrayList<>();
        JsonNode type = json.get("type");
        if (type == null || !type.isTextual() || !ALLOWED_CONTENT_TYPES.contains(type.asText())) {
            errors.add(error("type", "agent.content_type_not_allowed"));
        }
        for (String field : CONTENT_FORBIDDEN_FIELDS) {
            JsonNode value = json.get(field);
            if (present(value) && !(value.isContainerNode() && value.isEmpty())
                    && !(value.isTextual() && value.asText().isEmpty())) {
                errors.add(error(field, FIELD_NOT_ALLOWED));
            }
        }
        if (!httpsUrl(json.get("external_url"), true)) {
            errors.add(error("external_url", "agent.url_must_be_https"));
        }
        if (!httpsUrl(json.get("transcript_url"), false)) {
            errors.add(error("transcript_url", "agent.url_must_be_https"));
        }
        if (sectionId(json).isEmpty()) {
            errors.add(error(COURSE_SECTION_ID, "agent.section_required"));
        }
        return errors;
    }

    private List<Map<String, Object>> stateConflicts(String pattern, String path, JsonNode json) {
        if (!SECTIONS.equals(pattern) && !CONTENTS.equals(pattern)) {
            return List.of();
        }
        Optional<UUID> cohortId = pathCohortId(path);
        if (cohortId.isEmpty() || !isDraftCohort(cohortId.get())) {
            return List.of(error("course_cohort_id", "agent.cohort_not_draft"));
        }
        if (SECTIONS.equals(pattern)) {
            return List.of();
        }
        Optional<CourseSection> section = sectionId(json).flatMap(sections::findById);
        if (section.isEmpty() || !belongsTo(section.get(), cohortId.get())) {
            return List.of(error(COURSE_SECTION_ID, "agent.section_not_in_cohort"));
        }
        return section.get().isVisible() ? List.of(error(COURSE_SECTION_ID, "agent.section_visible")) : List.of();
    }

    // An unknown cohort, one of another organization and one the caller does not teach are all
    // false, so the answer is not an existence oracle.
    private boolean teachesCohortOf(String path, HttpServletRequest request) {
        Optional<UUID> cohortId = pathCohortId(path);
        Optional<UUID> callerId = callerId(request.getHeader(IdentityHeaders.USER_ID));
        return cohortId.isPresent() && callerId.isPresent()
                && professors.existsByCourseCohortIdAndProfessorIdAndActiveTrue(cohortId.get(), callerId.get());
    }

    // The gateway strips any client-sent X-Agent-Scopes and sets it only from the signed token.
    private static boolean hasScope(HttpServletRequest request, String scope) {
        String header = request.getHeader(IdentityHeaders.AGENT_SCOPES);
        return header != null && List.of(SCOPE_SEPARATOR.split(header.trim())).contains(scope);
    }

    private static boolean hasQuery(HttpServletRequest request) {
        String query = request.getQueryString();
        return (query != null && !query.isEmpty()) || !request.getParameterMap().isEmpty();
    }

    private static Optional<UUID> callerId(String header) {
        try {
            return header == null ? Optional.empty() : Optional.of(UUID.fromString(header.trim()));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    private boolean isDraftCohort(UUID cohortId) {
        return cohorts.findById(cohortId).map(cohort -> cohort.getStatus() == CohortStatus.DRAFT).orElse(false);
    }

    private static boolean belongsTo(CourseSection section, UUID cohortId) {
        return section.getCourseCohort() != null && cohortId.equals(section.getCourseCohort().getId());
    }

    private Optional<UUID> pathCohortId(String path) {
        String[] segments = path.substring(privatePath.length()).split("/", -1);
        try {
            return Optional.of(UUID.fromString(segments[2]));
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException malformed) {
            return Optional.empty();
        }
    }

    private static Optional<UUID> sectionId(JsonNode json) {
        JsonNode value = json.get(COURSE_SECTION_ID);
        if (value == null || !value.isTextual()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value.asText()));
        } catch (IllegalArgumentException malformed) {
            return Optional.empty();
        }
    }

    private static boolean httpsUrl(JsonNode value, boolean required) {
        if (!present(value)) {
            return !required;
        }
        if (!value.isTextual()) {
            return false;
        }
        try {
            URI uri = new URI(value.asText().trim());
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (java.net.URISyntaxException malformed) {
            return false;
        }
    }

    private static boolean present(JsonNode value) {
        return value != null && !value.isNull();
    }

    private static boolean sameUser(JsonNode professorId, String callerId) {
        return professorId.isTextual() && callerId != null
                && professorId.asText().equalsIgnoreCase(callerId.trim());
    }

    private JsonNode parse(byte[] body) {
        if (body.length == 0 || body.length > MAX_BODY_BYTES) {
            return null;
        }
        try {
            return objectMapper.readTree(body);
        } catch (IOException unreadable) {
            return null;
        }
    }

    static Map<String, Object> error(String field, String code) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("field", field);
        entry.put(CODE, code);
        entry.put("params", Map.of());
        entry.put("message", code);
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

    private void reject(HttpServletRequest request, HttpServletResponse response, HttpStatus status, URI type,
            String detail, List<Map<String, Object>> errors) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", type.toString());
        body.put("title", status.getReasonPhrase());
        body.put("status", status.value());
        body.put("detail", detail);
        body.put("instance", request.getRequestURI());
        body.put(CODE, ErrorTypes.codeFor(status));
        body.put("params", Map.of());
        body.put("errors", errors);
        body.put("message", detail);
        body.put("timestamp", DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(ProblemResponses.now()));
        String requestId = request.getHeader(IdentityHeaders.REQUEST_ID);
        if (requestId != null && !requestId.isBlank()) {
            body.put("request_id", requestId);
        }
        if (request.getRequestURI().startsWith(request.getContextPath() + privatePath + IMPORTS)) {
            // An agent never receives the document of an import, not even inside an error.
            body.put(DOCUMENT, null);
        }
        objectMapper.writeValue(response.getOutputStream(), body);
    }

    /**
     * One allowed method and path pattern.
     *
     * @param method HTTP method
     * @param pattern path under the private prefix; {@code {id}} matches exactly one canonical UUID segment
     */
    private record AgentRoute(String method, String pattern) {

        boolean matches(String path) {
            String[] expected = pattern.split("/", -1);
            String[] actual = path.split("/", -1);
            if (expected.length != actual.length) {
                return false;
            }
            for (int i = 0; i < expected.length; i++) {
                boolean variable = "{id}".equals(expected[i]);
                if (variable ? !cleanSegment(actual[i]) : !expected[i].equals(actual[i])) {
                    return false;
                }
            }
            return true;
        }

        private static boolean cleanSegment(String segment) {
            return UUID_SEGMENT.matcher(segment).matches();
        }
    }

    /**
     * Request wrapper that replays the bytes the guard already read. The forwarded body may differ in
     * size from the one the client sent (the import rewrite adds flags), and Spring's
     * {@code StringHttpMessageConverter} reads exactly Content-Length bytes, so the length is reported
     * from the forwarded bytes, never from the original request.
     */
    private static final class CachedBodyRequest extends HttpServletRequestWrapper {

        /** Name of the length header. */
        private static final String CONTENT_LENGTH = "Content-Length";

        /** Body bytes already read from the original request. */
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
            return CONTENT_LENGTH.equalsIgnoreCase(name) ? String.valueOf(body.length) : super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            return CONTENT_LENGTH.equalsIgnoreCase(name)
                    ? Collections.enumeration(List.of(String.valueOf(body.length))) : super.getHeaders(name);
        }

        @Override
        public int getIntHeader(String name) {
            return CONTENT_LENGTH.equalsIgnoreCase(name) ? body.length : super.getIntHeader(name);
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
