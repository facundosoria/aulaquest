package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentScopeMapper;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionRoutes;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.sql.git.SqlAssessmentRoutes;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.NonNull;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** Applies gateway identity and attempt-level authorization to private container routes. */
@SuppressWarnings("PMD.CommentSize")
public final class AssessmentGatewayIdentityFilter extends OncePerRequestFilter {

    /** Prefix shared by the assessment session and attempt routes. */
    private static final String ASSESSMENT_PREFIX = "/assessment/";
    /** Prefix for routes addressed to a session. */
    private static final String SESSION_PREFIX = ASSESSMENT_PREFIX + "sessions/";
    /** Suffix of the unauthenticated development ping route. */
    private static final String DEV_PING_SUFFIX = "/dev/ping";
    /** Route segment of the observational lifecycle status read. */
    private static final String STATUS_ROUTE = "status";
    /** Suffix of the attempt route that reserves the commit a desktop sealed at the deadline. */
    private static final String DEADLINE_UPLOAD_SUFFIX = "/deadline-upload";
    /** Suffix of the attempt route that submits the attempt. */
    private static final String SUBMIT_SUFFIX = "/submit";
    /** Route segment of the Git device-proof challenge. */
    private static final String GIT_CHALLENGE_ROUTE = "git/challenge";
    /** Verb of the challenge: only its issuance may use the deadline window, never the receive requests. */
    private static final String CHALLENGE_METHOD = "POST";
    /** Prefix of the session routes of the AI tutor and the assistant, all of them behind the AI scope. */
    private static final String AI_ROUTE_PREFIX = "ai/";

    /** Reads gateway-propagated identity headers. */
    private final RequestAttemptIdentityPort identities;
    /** Loads assessment sessions. */
    private final SessionStore sessions;
    /** Applies session state and scope authorization. */
    private final SessionAccessPolicy policy;
    /** Validates the assessment contract version. */
    private final ContractVersionPolicy contractVersions;
    /** Provides the current time. */
    private final Clock clock;
    /** Serializes problem responses. */
    private final JsonMapper json;
    /** Configured private API path prefix. */
    private final String privatePath;

    /** Creates the assessment identity filter.
     * @param identityPort reads gateway-propagated identity headers
     * @param sessionStore loads assessment sessions
     * @param accessPolicy applies session state and scope authorization
     * @param versionPolicy validates the assessment contract version
     * @param timeSource current time
     * @param jsonMapper serializes problem responses
     * @param privateApiPath configured private API path prefix
     */
    public AssessmentGatewayIdentityFilter(RequestAttemptIdentityPort identityPort, SessionStore sessionStore,
            SessionAccessPolicy accessPolicy, ContractVersionPolicy versionPolicy, Clock timeSource,
            JsonMapper jsonMapper, String privateApiPath) {
        this.identities = identityPort;
        this.sessions = sessionStore;
        this.policy = accessPolicy;
        this.contractVersions = versionPolicy;
        this.clock = timeSource;
        this.json = jsonMapper;
        this.privatePath = privateApiPath;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri.startsWith(privatePath + ASSESSMENT_PREFIX + "git/")) {
            return true;
        }
        if (uri.startsWith(privatePath + SESSION_PREFIX)) {
            String rest = uri.substring((privatePath + SESSION_PREFIX).length());
            int slash = rest.indexOf('/');
            if (slash < 0) {
                return true;
            }
            String route = rest.substring(slash + 1);
            // Every AI route needs the AI scope (SessionRoutes), so the filter covers the whole prefix: a new
            // assistant route cannot be forgotten here and silently run without a session principal.
            return !(route.startsWith("batches") || GIT_CHALLENGE_ROUTE.equals(route)
                    || "runs".equals(route) || route.startsWith(AI_ROUTE_PREFIX)
                    || "dev/ping".equals(route) || "dev/heartbeat".equals(route)
                    || "heartbeat".equals(route) || SessionRoutes.READY.equals(route) || "status".equals(route)
                    || route.startsWith("stack-layer/") || SessionRoutes.isRobotSkin(route));
        }
        return !uri.startsWith(privatePath + "/assessment/attempts/")
                || !(uri.endsWith(SUBMIT_SUFFIX) || uri.endsWith(DEADLINE_UPLOAD_SUFFIX)
                        || SqlAssessmentRoutes.matches(uri.substring(privatePath.length())));
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        try {
            SessionPrincipal principal = authenticate(request);
            request.setAttribute(SessionPrincipal.ATTRIBUTE, principal);
            chain.doFilter(request, response);
        } catch (RuntimeException failure) {
            Optional<ResponseEntity<ErrorApi>> refusal = SessionProblems.of(failure);
            if (refusal.isEmpty()) {
                throw failure;
            }
            response.setStatus(refusal.get().getStatusCode().value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write(json.writeValueAsString(refusal.get().getBody()));
        }
    }

    private SessionPrincipal authenticate(HttpServletRequest request) {
        String attemptId = identities.attemptId(request).orElseThrow(SessionTokenInvalidException::new);
        var scopes = AssessmentScopeMapper.map(request.getHeader(IdentityHeaders.ASSESSMENT_SCOPES));
        AssessmentSessionEntity session = sessionForRequest(request, attemptId)
                .orElseThrow(SessionTokenInvalidException::new);
        requirePathAttempt(request, session);
        contractVersions.require(request.getHeader(PublicSessionController.CONTRACT_HEADER));
        SessionScope required = requiredScope(request);
        if (required != null && !scopes.contains(required)) {
            throw new AssessmentAccessDeniedException();
        }
        if (required == null && !request.getRequestURI().endsWith(DEV_PING_SUFFIX)) {
            throw new AssessmentAccessDeniedException();
        }
        Instant now = clock.instant();
        if (STATUS_ROUTE.equals(routeOf(request))) {
            // The observational lifecycle read stays available after a revocation, but the credential itself
            // must still be unexpired; the gateway already validated its signature.
            if (!now.isBefore(session.getTokenExpiresAt())) {
                throw new SessionExpiredException();
            }
        } else if (isGitChallenge(request)) {
            // The policy decides with the pending claim: the bounded SUBMIT path after the cutoff, GIT before it.
            policy.authorizeGitChallenge(session, scopes, now);
        } else {
            policy.authorize(session, required, now);
        }
        return new SessionPrincipal(session.getId(), attemptId, session.getStudentId(), session.getDeviceKeyId(),
                session.getDevicePublicKey(), scopes);
    }

    /**
     * Tells whether this request is the Git device-proof challenge. Only its {@code POST} gets the claim-aware
     * authorization: the receive requests keep their own independent upload id, device proof and ref checks, and
     * every other Git, SQL, AI or read route keeps the ordinary authorization.
     * @param request the authenticated request
     * @return true only for the POST of the challenge route of a session
     */
    private boolean isGitChallenge(HttpServletRequest request) {
        return CHALLENGE_METHOD.equals(request.getMethod()) && GIT_CHALLENGE_ROUTE.equals(routeOf(request));
    }

    private String routeOf(HttpServletRequest request) {
        String path = request.getRequestURI().substring(privatePath.length());
        if (!path.startsWith(SESSION_PREFIX)) {
            return "";
        }
        String remainder = path.substring(SESSION_PREFIX.length());
        int slash = remainder.indexOf('/');
        return slash < 0 ? "" : remainder.substring(slash + 1);
    }

    private Optional<AssessmentSessionEntity> sessionForRequest(HttpServletRequest request, String attemptId) {
        String path = request.getRequestURI().substring(privatePath.length());
        if (!path.startsWith(SESSION_PREFIX)) {
            return sessions.latestOf(attemptId);
        }
        String remainder = path.substring(SESSION_PREFIX.length());
        int slash = remainder.indexOf('/');
        if (slash <= 0) {
            return Optional.empty();
        }
        UUID sessionId;
        try {
            sessionId = UUID.fromString(remainder.substring(0, slash));
        } catch (IllegalArgumentException invalidSessionId) {
            return Optional.empty();
        }
        Optional<AssessmentSessionEntity> session = sessions.findById(sessionId);
        if (session.isEmpty() || !attemptId.equals(session.get().getAttemptId())) {
            throw new AssessmentAccessDeniedException();
        }
        return session;
    }

    private void requirePathAttempt(HttpServletRequest request, AssessmentSessionEntity session) {
        String path = request.getRequestURI().substring(privatePath.length());
        if (path.startsWith(SESSION_PREFIX)) {
            String remainder = path.substring(SESSION_PREFIX.length());
            int slash = remainder.indexOf('/');
            if (slash <= 0 || !session.getId().toString().equalsIgnoreCase(remainder.substring(0, slash))) {
                throw new AssessmentAccessDeniedException();
            }
        } else if (path.startsWith("/assessment/attempts/")) {
            String remainder = path.substring("/assessment/attempts/".length());
            int slash = remainder.indexOf('/');
            if (slash <= 0 || !session.getAttemptId().equals(remainder.substring(0, slash))) {
                throw new AssessmentAccessDeniedException();
            }
        } else {
            throw new AssessmentAccessDeniedException();
        }
    }

    private SessionScope requiredScope(HttpServletRequest request) {
        String path = request.getRequestURI().substring(privatePath.length());
        if (path.startsWith(SESSION_PREFIX)) {
            String remainder = path.substring(SESSION_PREFIX.length());
            int slash = remainder.indexOf('/');
            if (slash < 0) {
                throw new AssessmentAccessDeniedException();
            }
            return SessionRoutes.requiredScope(remainder.substring(slash + 1), request.getParameter("scope"))
                    .orElse(null);
        }
        if (path.endsWith(SUBMIT_SUFFIX) || path.endsWith(DEADLINE_UPLOAD_SUFFIX)) {
            return SessionScope.SUBMIT;
        }
        // The SQL routes of the attempt reuse GIT: the answer lives in the repository and the scope ends at close.
        if (SqlAssessmentRoutes.matches(path)) {
            return SessionScope.GIT;
        }
        return null;
    }
}
