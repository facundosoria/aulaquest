package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.infrastructure.AssessmentGitProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.IssuedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SignatureChallengePort;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Issuing the device proof challenge bound to the session (GIT-018, CON-209). */
class GitChallengeControllerTest {

    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");

    private final UUID sessionId = UUID.randomUUID();

    private final SignatureChallengePort challenges = mock(SignatureChallengePort.class);

    private final GitChallengeController controller;

    private GitChallengeControllerTest() {
        AssessmentGitProperties properties = mock(AssessmentGitProperties.class);
        when(properties.challengeTtl()).thenReturn(Duration.ofSeconds(60));
        this.controller = new GitChallengeController(challenges, properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private MockHttpServletRequest request(UUID principalSession) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/x");
        request.setAttribute(SessionPrincipal.ATTRIBUTE, new SessionPrincipal(principalSession, "attempt-1",
                "student-1", "key", "raw-key", Set.of(SessionScope.GIT)));
        return request;
    }

    @Test
    void issuesAChallengeBoundToTheSessionAndAttempt() {
        Instant expiresAt = NOW.plusSeconds(60);
        when(challenges.issue(anyString(), anyString(), any(), any()))
                .thenReturn(new IssuedSignatureChallenge("challenge-id", "challenge-value", expiresAt));

        GitChallengeResponse response = controller.issue(sessionId, request(sessionId));

        assertThat(response.challengeId()).isEqualTo("challenge-id");
        assertThat(response.challenge()).isEqualTo("challenge-value");
        assertThat(response.expiresAt()).isEqualTo(expiresAt);
    }

    @Test
    void refusesAnUnauthenticatedRequest() {
        assertThatThrownBy(() -> controller.issue(sessionId, new MockHttpServletRequest("POST", "/x")))
                .isInstanceOf(GitProxyException.class)
                .satisfies(error -> assertThat(((GitProxyException) error).failure())
                        .isEqualTo(GitProxyFailure.SESSION_TOKEN_INVALID));
    }

    @Test
    void refusesASessionOfAnotherCaller() {
        assertThatThrownBy(() -> controller.issue(sessionId, request(UUID.randomUUID())))
                .isInstanceOf(GitProxyException.class)
                .satisfies(error -> assertThat(((GitProxyException) error).failure())
                        .isEqualTo(GitProxyFailure.ACCESS_DENIED));
    }
}
