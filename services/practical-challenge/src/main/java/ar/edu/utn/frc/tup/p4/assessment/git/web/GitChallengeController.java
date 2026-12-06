package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.infrastructure.AssessmentGitProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.IssuedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SignatureChallengePort;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.util.UUID;

/**
 * Issues the device proof challenge of the Git transport (GIT-018, CON-209). It
 * sits on the session route family, so the session token filter authenticates it
 * and requires the {@code GIT} scope; the challenge is bound to the session and the
 * attempt of the token, never to client input.
 */
@RestController
@SuppressWarnings("PMD.CommentSize")
public class GitChallengeController {

    /** Source of the challenges. */
    private final SignatureChallengePort challenges;

    /** Proxy configuration with the challenge TTL. */
    private final AssessmentGitProperties properties;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the controller.
     * @param challengePort source of the challenges
     * @param gitProperties proxy configuration
     * @param timeSource time source
     */
    public GitChallengeController(SignatureChallengePort challengePort, AssessmentGitProperties gitProperties,
            Clock timeSource) {
        this.challenges = challengePort;
        this.properties = gitProperties;
        this.clock = timeSource;
    }

    /**
     * Issues a challenge for the session of the gateway-authenticated attempt.
     * @param sessionId the session named by the path
     * @param request the authenticated request
     * @return the challenge the app must sign
     */
    @PostMapping("${app.api.private-path}/assessment/sessions/{sessionId}/git/challenge")
    public GitChallengeResponse issue(@PathVariable UUID sessionId, HttpServletRequest request) {
        SessionPrincipal principal = (SessionPrincipal) request.getAttribute(SessionPrincipal.ATTRIBUTE);
        if (principal == null) {
            throw new GitProxyException(GitProxyFailure.SESSION_TOKEN_INVALID,
                    "The gateway assessment identity is not valid");
        }
        if (!principal.sessionId().equals(sessionId)) {
            throw new GitProxyException(GitProxyFailure.ACCESS_DENIED,
                    "The session does not match the gateway assessment identity");
        }
        IssuedSignatureChallenge issued = challenges.issue(sessionId.toString(), principal.attemptId(),
                clock.instant(), properties.challengeTtl());
        return new GitChallengeResponse(issued.challengeId(), issued.challenge(), issued.expiresAt());
    }
}
