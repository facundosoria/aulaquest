package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.application.GitProxyAuthenticator;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequestValidator;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.IssuedSignatureChallenge;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.InMemorySignatureChallengeStore;
import ar.edu.utn.frc.tup.p4.assessment.session.web.GatewayRequestAttemptIdentityAdapter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GitProxyAuthenticationFilterTest {

    private static final String PRIVATE_PATH = "/api/practical-challenge";
    private static final Instant NOW = Instant.parse("2026-10-05T12:00:00Z");
    private static final String ATTEMPT = "attempt-1";
    private final UUID sessionId = UUID.randomUUID();
    private final UUID installId = UUID.randomUUID();
    private final DeviceKeyFixture device = new DeviceKeyFixture();
    private final SessionStore sessions = mock(SessionStore.class);
    private final SessionAccessPolicy policy = mock(SessionAccessPolicy.class);
    private final DeadlineUploadClaimService uploads = mock(DeadlineUploadClaimService.class);
    private final InMemorySignatureChallengeStore challenges = new InMemorySignatureChallengeStore();
    private final AssessmentProperties assessment = mock(AssessmentProperties.class);
    private GitProxyAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        when(assessment.enabled()).thenReturn(true);
        AssessmentSessionEntity session = AssessmentSessionEntity.builder().id(sessionId).attemptId(ATTEMPT)
                .studentId("student-1").activeAttemptId(ATTEMPT).state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE).deviceKeyId(device.keyId()).devicePublicKey(spki(device))
                .installId(installId).appVersion("1.0.0").os("Windows 11")
                .tokenExpiresAt(NOW.plus(Duration.ofMinutes(30))).scopes("GIT,INGEST,SUBMIT").createdAt(NOW).build();
        when(sessions.activeOf(ATTEMPT)).thenReturn(java.util.Optional.of(session));
        doNothing().when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        filter = new GitProxyAuthenticationFilter(new GitSmartRequestValidator(PRIVATE_PATH),
                new GitProxyAuthenticator(sessions, policy, challenges, uploads), assessment, clock,
                JsonMapper.builder().build(), new ContractVersionPolicy(assessmentProperties()),
                new GatewayRequestAttemptIdentityAdapter());
    }

    private static AssessmentProperties assessmentProperties() {
        return new AssessmentProperties(Duration.ofMinutes(5), "tpi-assessment", "unused", 10,
                Duration.ofHours(1), null, new AssessmentProperties.Session(Duration.ofMinutes(30),
                Duration.ofMinutes(10), 20, Duration.ofMinutes(2), Set.of(1),
                new AssessmentProperties.RateLimit(10, Duration.ofMinutes(1), "X-Forwarded-For")));
    }

    private MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE_PATH + "/assessment/git/"
                + sessionId + "/repo.git/info/refs");
        request.setQueryString("service=git-upload-pack");
        request.addHeader("X-Assessment-Contract", "1.0");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.git");
        IssuedSignatureChallenge issued = challenges.issue(sessionId.toString(), ATTEMPT, NOW, Duration.ofSeconds(60));
        request.addHeader(GitProxyAuthenticationFilter.CHALLENGE_HEADER, issued.challengeId());
        request.addHeader(GitProxyAuthenticationFilter.INSTALL_ID_HEADER, installId.toString());
        request.addHeader(GitProxyAuthenticationFilter.DEVICE_PROOF_HEADER, device.sign(issued.challenge()));
        return request;
    }

    @Test
    void authenticatesPrivateGitUsingGatewayIdentityAndDeviceProof() throws Exception {
        MockHttpServletRequest request = request();
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(request.getAttribute(GitSessionContext.ATTRIBUTE)).isInstanceOf(GitSessionContext.class)
                .extracting(value -> ((GitSessionContext) value).attemptId()).isEqualTo(ATTEMPT);
    }

    @Test
    void onlyTheReservedReceiveWithBothScopesIsAllowedAfterCutoff() throws Exception {
        doThrow(new AttemptNotActiveException()).when(policy).authorize(any(), eq(SessionScope.GIT), eq(NOW));
        UUID id = UUID.randomUUID();
        DeadlineUploadClaim upload = new DeadlineUploadClaim(id, "2".repeat(40), NOW.plusSeconds(60));
        when(uploads.findAuthorizedUpload(ATTEMPT, sessionId, id, NOW)).thenReturn(Optional.of(upload));

        MockHttpServletRequest ordinary = request();
        ordinary.setQueryString("service=git-receive-pack");
        assertThat(statusOf(ordinary)).isEqualTo(409);

        MockHttpServletRequest fetch = request();
        fetch.addHeader(GitProxyAuthenticationFilter.DEADLINE_UPLOAD_HEADER, id.toString());
        assertThat(statusOf(fetch)).isEqualTo(403);

        MockHttpServletRequest missingScope = request();
        missingScope.setQueryString("service=git-receive-pack");
        missingScope.addHeader(GitProxyAuthenticationFilter.DEADLINE_UPLOAD_HEADER, id.toString());
        assertThat(statusOf(missingScope)).isEqualTo(403);

        MockHttpServletRequest finalReceive = request();
        finalReceive.setQueryString("service=git-receive-pack");
        finalReceive.removeHeader(IdentityHeaders.ASSESSMENT_SCOPES);
        finalReceive.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.git,assessment.submit");
        finalReceive.addHeader(GitProxyAuthenticationFilter.DEADLINE_UPLOAD_HEADER, id.toString());
        assertThat(statusOf(finalReceive)).isEqualTo(200);
        assertThat((GitSessionContext) finalReceive.getAttribute(GitSessionContext.ATTRIBUTE))
                .extracting(GitSessionContext::deadlineUpload).isEqualTo(upload);
    }

    private int statusOf(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response.getStatus();
    }

    @Test
    void refusesGitWithoutAssessmentPrincipalType() throws Exception {
        MockHttpServletRequest request = request();
        request.removeHeader(IdentityHeaders.PRINCIPAL_TYPE);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
    }

    @Test
    void refusesGitWhenTheAssessmentEnvironmentIsDisabled() throws Exception {
        when(assessment.enabled()).thenReturn(false);
        MockHttpServletRequest request = request();
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getContentAsString()).contains("assessment-disabled")
                .contains("\"code\":\"PRACTICAL_ASSESSMENT_DISABLED\"");
    }

    @Test
    void requiresAnAssessmentPrincipalType() throws Exception {
        MockHttpServletRequest request = request();
        request.removeHeader(IdentityHeaders.PRINCIPAL_TYPE);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("authentication-required")
                .contains("\"code\":\"UNAUTHENTICATED\"");
    }

    @Test
    void deniesGitWithInvalidAssessmentScopes() throws Exception {
        MockHttpServletRequest request = request();
        request.removeHeader(IdentityHeaders.ASSESSMENT_SCOPES);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, "assessment.bogus");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("access-denied");
    }

    @Test
    void rejectsBasicAuthenticationForGit() throws Exception {
        MockHttpServletRequest request = request();
        request.addHeader("Authorization", "Basic dXNlcjpwYXNz");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("session-token-invalid");
    }

    private static String spki(DeviceKeyFixture key) {
        byte[] prefix = java.util.HexFormat.of().parseHex("302a300506032b6570032100");
        byte[] raw = Base64.getDecoder().decode(key.publicKeyBase64());
        byte[] encoded = java.util.Arrays.copyOf(prefix, prefix.length + raw.length);
        System.arraycopy(raw, 0, encoded, prefix.length, raw.length);
        return Base64.getEncoder().encodeToString(encoded);
    }
}
