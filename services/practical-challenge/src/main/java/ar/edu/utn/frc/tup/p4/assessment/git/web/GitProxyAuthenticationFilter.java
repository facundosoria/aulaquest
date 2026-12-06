package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.application.GitAuthAttempt;
import ar.edu.utn.frc.tup.p4.assessment.git.application.GitProxyAuthenticator;
import ar.edu.utn.frc.tup.p4.assessment.git.application.GitProxyAuthenticator.AuthenticatedGit;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequest;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequestValidator;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentScopeMapper;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.web.RequestAttemptIdentityPort;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.Enumeration;
import java.util.UUID;

/**
 * Authenticates a Git Smart HTTP request before any byte of its body is read
 * (GIT-002, GIT-015, GIT-018). It validates the exact path, fails closed when the
 * environment is off, and delegates the credential check to the authenticator,
 * which combines the gateway-propagated attempt identity with the device proof. Nothing reaches
 * upstream unless the request is a known session with a valid proof.
 */
@SuppressWarnings("PMD.CommentSize")
public final class GitProxyAuthenticationFilter extends OncePerRequestFilter {

    /** Header a device proof challenge identifier travels in. */
    public static final String CHALLENGE_HEADER = "X-Assessment-Challenge-Id";

    /** Header the app installation identifier travels in. */
    public static final String INSTALL_ID_HEADER = "X-Assessment-Install-Id";

    /** Header the device proof signature travels in. */
    public static final String DEVICE_PROOF_HEADER = "X-Assessment-Device-Proof";

    /** Identifies the reserved upload on a deadline receive request. */
    public static final String DEADLINE_UPLOAD_HEADER = "X-Assessment-Deadline-Upload";

    /** Authorization header, used only to reject Basic authentication. */
    private static final String AUTHORIZATION_HEADER = "Authorization";

    /** Gateway-propagated assessment identity. */
    private final RequestAttemptIdentityPort identities;

    /** Strict matcher of the Smart HTTP path. */
    private final GitSmartRequestValidator validator;

    /** The credential authenticator. */
    private final GitProxyAuthenticator authenticator;

    /** Module configuration, to fail closed when the environment is off. */
    private final AssessmentProperties assessment;

    /** Time source. */
    private final Clock clock;

    /** Writes the refusal answers. */
    private final JsonMapper json;

    /** Shared public-contract version check. */
    private final ContractVersionPolicy contractVersions;

    /**
     * Creates the filter.
     * @param requestValidator the Smart HTTP path validator
     * @param proxyAuthenticator the credential authenticator
     * @param assessmentProperties module configuration
     * @param timeSource time source
     * @param jsonMapper writes the refusal answers
     * @param versions shared public-contract version check
     * @param identityPort reads the gateway-propagated assessment identity
     */
    public GitProxyAuthenticationFilter(GitSmartRequestValidator requestValidator,
            GitProxyAuthenticator proxyAuthenticator, AssessmentProperties assessmentProperties,
            Clock timeSource, JsonMapper jsonMapper, ContractVersionPolicy versions,
            RequestAttemptIdentityPort identityPort) {
        super();
        this.validator = requestValidator;
        this.authenticator = proxyAuthenticator;
        this.assessment = assessmentProperties;
        this.clock = timeSource;
        this.json = jsonMapper;
        this.contractVersions = versions;
        this.identities = identityPort;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !validator.covers(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            request.setAttribute(GitSessionContext.ATTRIBUTE, authenticate(request));
        } catch (GitProxyException refusal) {
            GitProblems.write(response, refusal, json);
            return;
        }
        chain.doFilter(request, response);
    }

    private GitSessionContext authenticate(HttpServletRequest request) {
        String method = request.getMethod();
        validator.validateMethod(request.getRequestURI(), request.getQueryString(), method);
        GitSmartRequest smart = validator.validate(request.getRequestURI(), request.getQueryString());
        if (!assessment.enabled()) {
            throw new GitProxyException(GitProxyFailure.ASSESSMENT_DISABLED,
                    "The assessment environment is not enabled");
        }
        contractVersions.require(request.getHeader("X-Assessment-Contract"));
        rejectAlternativeCredentials(request);
        String attemptId = identities.attemptId(request).orElseThrow(() ->
                new GitProxyException(GitProxyFailure.AUTHENTICATION_REQUIRED,
                        "The Git request needs gateway-validated attempt identity"));
        if (!"assessment".equals(request.getHeader(IdentityHeaders.PRINCIPAL_TYPE))) {
            throw new GitProxyException(GitProxyFailure.AUTHENTICATION_REQUIRED,
                    "The Git request needs an assessment principal");
        }
        java.util.Set<SessionScope> scopes;
        try {
            scopes = AssessmentScopeMapper.map(request.getHeader(IdentityHeaders.ASSESSMENT_SCOPES));
        } catch (RuntimeException denied) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED,
                    "The assessment scopes are not valid", denied);
        }
        GitAuthAttempt attempt = new GitAuthAttempt(attemptId, scopes,
                request.getHeader(CHALLENGE_HEADER), request.getHeader(INSTALL_ID_HEADER),
                request.getHeader(DEVICE_PROOF_HEADER), smart.sessionId(), clock.instant());
        AuthenticatedGit authenticated = authenticator.authenticate(attempt, uploadId(request, smart));
        AssessmentSessionEntity session = authenticated.session();
        return new GitSessionContext(session.getId(), session.getAttemptId(), session.getStudentId(), smart,
                authenticated.upload());
    }

    private static UUID uploadId(HttpServletRequest request, GitSmartRequest smart) {
        Enumeration<String> values = request.getHeaders(DEADLINE_UPLOAD_HEADER);
        if (!values.hasMoreElements()) {
            return null;
        }
        if (!smart.service().isReceive()) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED);
        }
        String value = values.nextElement();
        if (values.hasMoreElements()) {
            throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "Ambiguous deadline upload id");
        }
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equals(value)) {
                return id;
            }
        } catch (IllegalArgumentException invalid) {
            throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "Invalid deadline upload id", invalid);
        }
        throw new GitProxyException(GitProxyFailure.BAD_REQUEST, "Invalid deadline upload id");
    }

    private static void rejectAlternativeCredentials(HttpServletRequest request) {
        String authorization = request.getHeader(AUTHORIZATION_HEADER);
        if (authorization != null && authorization.regionMatches(true, 0, "Basic ", 0, "Basic ".length())) {
            throw new GitProxyException(GitProxyFailure.SESSION_TOKEN_INVALID,
                    "Basic authentication is not supported for Git transport");
        }
    }
}
