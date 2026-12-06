package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.web;

import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitChallengeAccessPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitCredentialPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitPrincipal;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityReason;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityRecorder;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

/**
 * Authenticates every teacher Git Smart HTTP request before any byte of its body
 * is read. The client uses Basic authentication with the fixed non-secret user
 * {@code teacher-git} and A's opaque bearer as the password. The credential is
 * validated on every request, then the path challenge is compared with the
 * credential binding and with the current challenge owner/repository.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class TeacherGitAuthenticationFilter extends OncePerRequestFilter {

    /** Fixed, non-secret Basic user of the teacher Git route. */
    public static final String USERNAME = "teacher-git";

    /** Header that carries Basic credentials. */
    private static final String AUTHORIZATION = "Authorization";

    /** Basic authentication scheme. */
    private static final String BASIC = "Basic ";

    /** Authority the filter grants once the credential is accepted. */
    private static final String AUTHORITY = "AUTHORING_GIT";

    /** Basic realm of the route. */
    private static final String REALM = "Basic realm=\"practical-challenge-git\"";

    /** Strict path matcher. */
    private final TeacherGitRouteValidator validator;

    /** A's credential authenticator. */
    private final TeacherGitCredentialPort credentials;

    /** A's current owner and repository resolver. */
    private final TeacherGitChallengeAccessPort challenges;

    /** A's operation history recorder. */
    private final TeacherGitActivityRecorder recorder;

    /**
     * Creates the filter.
     * @param routeValidator strict route matcher
     * @param credentialPort A's credential authenticator
     * @param challengeAccessPort A's challenge access resolver
     * @param activityRecorder A's operation history recorder
     */
    public TeacherGitAuthenticationFilter(TeacherGitRouteValidator routeValidator,
            TeacherGitCredentialPort credentialPort, TeacherGitChallengeAccessPort challengeAccessPort,
            TeacherGitActivityRecorder activityRecorder) {
        super();
        this.validator = routeValidator;
        this.credentials = credentialPort;
        this.challenges = challengeAccessPort;
        this.recorder = activityRecorder;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !validator.covers(request.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            TeacherGitRequestContext context = authenticate(request);
            request.setAttribute(TeacherGitRequestContext.ATTRIBUTE, context);
            authenticateSecurityContext(context);
        } catch (TeacherGitAuthenticationException refusal) {
            writeRefusal(response, refusal.status(), refusal.getMessage());
            return;
        }
        chain.doFilter(request, response);
    }

    private TeacherGitRequestContext authenticate(HttpServletRequest request) {
        TeacherGitSmartRequest smart;
        try {
            smart = validator.validate(request.getRequestURI(), request.getQueryString());
            validator.validateMethod(request.getRequestURI(), request.getQueryString(), request.getMethod());
        } catch (TeacherGitRouteException invalid) {
            // An unknown path (404) or an invalid query (400) is a client error. It used to escape the
            // filter and answer 500.
            throw new TeacherGitAuthenticationException(invalid.status(), invalid.getMessage());
        }
        String bearer = bearerOf(request);
        TeacherGitPrincipal principal = credentials.authenticate(bearer)
                .orElseThrow(() -> new TeacherGitAuthenticationException(TeacherGitHttpStatus.UNAUTHORIZED,
                        "The teacher Git credential is not valid"));
        if (!principal.challengeId().equals(smart.challengeId())) {
            record(principal, TeacherGitActivityAction.GIT_AUTHENTICATION,
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.WRONG_CHALLENGE);
            throw new TeacherGitAuthenticationException(TeacherGitHttpStatus.FORBIDDEN,
                    "The teacher Git credential is not valid for this challenge");
        }
        TeacherGitChallengeAccess access = challenges.resolve(smart.challengeId(), principal.ownerUserId())
                .orElse(null);
        if (access == null) {
            record(principal, TeacherGitActivityAction.GIT_AUTHENTICATION,
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.CHALLENGE_ACCESS_DENIED);
            throw new TeacherGitAuthenticationException(TeacherGitHttpStatus.FORBIDDEN,
                    "The teacher Git credential is not valid for this challenge");
        }
        if (!teacherOwnsCurrentRepository(access, principal)) {
            record(principal, TeacherGitActivityAction.GIT_AUTHENTICATION,
                    TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.REPOSITORY_MISMATCH);
            throw new TeacherGitAuthenticationException(TeacherGitHttpStatus.FORBIDDEN,
                    "The teacher Git credential is not valid for this repository");
        }
        rejectReadOnlyWrite(principal, smart);
        return new TeacherGitRequestContext(principal, access, smart.challengeId(), smart.service());
    }

    private void rejectReadOnlyWrite(TeacherGitPrincipal principal, TeacherGitSmartRequest smart) {
        if (!smart.service().isReceive() || principal.accessMode() != TeacherGitAccessMode.READ_ONLY) {
            return;
        }
        TeacherGitActivityAction action = smart.service().isInfoRefs()
                ? TeacherGitActivityAction.GIT_DISCOVERY : TeacherGitActivityAction.GIT_WRITE;
        record(principal, action, TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.READ_ONLY);
        throw new TeacherGitAuthenticationException(TeacherGitHttpStatus.FORBIDDEN,
                "The teacher Git credential is read-only for this operation");
    }

    private void record(TeacherGitPrincipal principal, TeacherGitActivityAction action,
            TeacherGitActivityOutcome outcome, TeacherGitActivityReason reason) {
        try {
            recorder.recordGitOperation(principal.authorizationId(), action, outcome, reason);
        } catch (RuntimeException ignored) {
            // Audit persistence must never turn a refusal or an accepted Git request into a different answer.
        }
    }

    private static boolean teacherOwnsCurrentRepository(TeacherGitChallengeAccess access,
            TeacherGitPrincipal principal) {
        return access.ownerUserId().equals(principal.ownerUserId())
                && access.canonicalRepositoryUrl().equalsIgnoreCase(principal.canonicalRepositoryUrl());
    }

    private static String bearerOf(HttpServletRequest request) {
        String header = request.getHeader(AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, BASIC, 0, BASIC.length())) {
            throw new TeacherGitAuthenticationException(TeacherGitHttpStatus.UNAUTHORIZED,
                    "The teacher Git route needs Basic authentication");
        }
        String encoded = header.substring(BASIC.length()).trim();
        String decoded;
        try {
            decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException invalid) {
            throw new TeacherGitAuthenticationException(TeacherGitHttpStatus.UNAUTHORIZED, "The Basic credential is malformed");
        }
        int separator = decoded.indexOf(':');
        if (separator < 0 || !USERNAME.equals(decoded.substring(0, separator))) {
            throw new TeacherGitAuthenticationException(TeacherGitHttpStatus.UNAUTHORIZED, "The Basic credential is not valid");
        }
        String bearer = decoded.substring(separator + 1);
        if (bearer.isBlank()) {
            throw new TeacherGitAuthenticationException(TeacherGitHttpStatus.UNAUTHORIZED, "The Basic credential is not valid");
        }
        return bearer;
    }

    private static void authenticateSecurityContext(TeacherGitRequestContext context) {
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                context.principal().authorizationId().toString(), null,
                List.of(new SimpleGrantedAuthority(AUTHORITY)));
        SecurityContext securityContext = SecurityContextHolder.createEmptyContext();
        securityContext.setAuthentication(authentication);
        SecurityContextHolder.setContext(securityContext);
    }

    private static void writeRefusal(HttpServletResponse response, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (status == HttpServletResponse.SC_UNAUTHORIZED) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, REALM);
        }
        response.setContentType(MediaType.TEXT_PLAIN_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(Optional.ofNullable(message).orElse("Authentication required"));
    }
}
