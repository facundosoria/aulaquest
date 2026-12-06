package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionLiveness;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionState;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentSessionEntity;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.SessionStore;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;

class AssessmentGatewayIdentityFilterTest {

    private static final String PRIVATE_PATH = "/api/practical-challenge";
    private static final String ATTEMPT = "attempt-a";
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-09T00:00:00Z");
    private final SessionStore sessions = mock(SessionStore.class);
    private final SessionAccessPolicy policy = mock(SessionAccessPolicy.class);
    private final AssessmentSessionEntity session = sessionWithScopes(SESSION_ID, ATTEMPT, "INGEST,GIT,AI,SUBMIT");
    private final AssessmentGatewayIdentityFilter filter;

    AssessmentGatewayIdentityFilterTest() {
        when(sessions.findById(any(UUID.class))).thenReturn(Optional.of(session));
        when(sessions.latestOf(ATTEMPT)).thenReturn(Optional.of(session));
        when(sessions.latestOf("forged-attempt")).thenReturn(Optional.of(session));
        AssessmentProperties properties = new AssessmentProperties(java.time.Duration.ofMinutes(5),
                "tpi-assessment", "unused", 10, java.time.Duration.ofHours(1), null,
                new AssessmentProperties.Session(java.time.Duration.ofMinutes(30),
                        java.time.Duration.ofMinutes(10), 20, java.time.Duration.ofMinutes(2), Set.of(1),
                        new AssessmentProperties.RateLimit(10, java.time.Duration.ofMinutes(1), "X-Forwarded-For")));
        filter = new AssessmentGatewayIdentityFilter(new GatewayRequestAttemptIdentityAdapter(), sessions,
                policy, new ContractVersionPolicy(properties),
                Clock.fixed(NOW, ZoneOffset.UTC), JsonMapper.builder().build(), PRIVATE_PATH);
    }

    private static AssessmentSessionEntity sessionWithScopes(UUID id, String attemptId, String scopes) {
        return AssessmentSessionEntity.builder().id(id).attemptId(attemptId)
                .studentId("student-a").activeAttemptId(attemptId).state(SessionState.ACTIVE)
                .liveness(SessionLiveness.ONLINE).deviceKeyId("key").devicePublicKey("public-key")
                .installId(UUID.randomUUID()).appVersion("1").os("test")
                .tokenExpiresAt(Instant.parse("2026-10-10T00:00:00Z")).scopes(scopes)
                .createdAt(Instant.parse("2026-10-09T00:00:00Z")).build();
    }

    private MockHttpServletRequest request(UUID pathSession) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/sessions/" + pathSession + "/dev/ping");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES,
                "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
        request.addHeader("X-Assessment-Contract", "1.0");
        return request;
    }

    private MockHttpServletRequest runObservationRequest(String scopes) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", PRIVATE_PATH
                + "/assessment/sessions/" + SESSION_ID + "/runs");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, scopes);
        request.addHeader("X-Assessment-Contract", "1.0");
        return request;
    }

    @Test
    void gatewayAssessmentIdentityCreatesSessionPrincipal() throws Exception {
        MockHttpServletRequest request = request(SESSION_ID);
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        SessionPrincipal principal = (SessionPrincipal) request.getAttribute(SessionPrincipal.ATTRIBUTE);
        assertThat(principal.attemptId()).isEqualTo(ATTEMPT);
    }

    private MockHttpServletRequest gitChallengeRequest(UUID pathSession, String method, String scopes) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, PRIVATE_PATH
                + "/assessment/sessions/" + pathSession + "/git/challenge");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, scopes);
        request.addHeader("X-Assessment-Contract", "1.0");
        return request;
    }

    @Test
    void gitChallengePostUsesTheClaimAwareAuthorization() throws Exception {
        MockHttpServletRequest request = gitChallengeRequest(SESSION_ID, "POST",
                "assessment.ingest,assessment.git,assessment.ai,assessment.submit");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        verify(policy).authorizeGitChallenge(session, Set.of(SessionScope.INGEST, SessionScope.GIT,
                SessionScope.AI, SessionScope.SUBMIT), NOW);
        verify(policy, never()).authorize(any(), any(), any());
        SessionPrincipal principal = (SessionPrincipal) request.getAttribute(SessionPrincipal.ATTRIBUTE);
        assertThat(principal.sessionId()).isEqualTo(SESSION_ID);
    }

    @Test
    void gitChallengePostStillRequiresTheGatewayGitScope() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(gitChallengeRequest(SESSION_ID, "POST", "assessment.submit"), response,
                new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        verify(policy, never()).authorizeGitChallenge(any(), any(), any());
    }

    @Test
    void gitChallengeGetKeepsTheOrdinaryGitAuthorization() throws Exception {
        filter.doFilter(gitChallengeRequest(SESSION_ID, "GET", "assessment.git"), new MockHttpServletResponse(),
                new MockFilterChain());

        verify(policy).authorize(session, SessionScope.GIT, NOW);
        verify(policy, never()).authorizeGitChallenge(any(), any(), any());
    }

    @Test
    void genericGitRoutesKeepTheOrdinaryGitAuthorization() throws Exception {
        filter.doFilter(sqlRequest(ATTEMPT, "/sql/run", "assessment.git"), new MockHttpServletResponse(),
                new MockFilterChain());

        verify(policy).authorize(session, SessionScope.GIT, NOW);
        verify(policy, never()).authorizeGitChallenge(any(), any(), any());
    }

    @Test
    void runObservationRouteRefusesASessionWithoutTheIngestScope() throws Exception {
        MockHttpServletRequest request = runObservationRequest("assessment.git,assessment.ai,assessment.submit");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("access-denied");
    }

    @Test
    void runObservationRouteAcceptsTheIngestScope() throws Exception {
        MockHttpServletRequest request = runObservationRequest(
                "assessment.ingest,assessment.git,assessment.ai,assessment.submit");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        SessionPrincipal principal = (SessionPrincipal) request.getAttribute(SessionPrincipal.ATTRIBUTE);
        assertThat(principal.sessionId()).isEqualTo(SESSION_ID);
    }

    private MockHttpServletRequest robotSkinRequest(UUID pathSession, String route, String scopes) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/sessions/" + pathSession + "/" + route);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, scopes);
        request.addHeader("X-Assessment-Contract", "1.0");
        return request;
    }

    @Test
    void robotSkinRoutesGetASessionPrincipalWithTheIngestScope() throws Exception {
        for (String route : new String[] {"robot-skins", "robot-skin"}) {
            MockHttpServletRequest request = robotSkinRequest(SESSION_ID, route, "assessment.ingest");

            filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

            SessionPrincipal principal = (SessionPrincipal) request.getAttribute(SessionPrincipal.ATTRIBUTE);
            assertThat(principal.studentId()).isEqualTo("student-a");
        }
    }

    @Test
    void robotSkinRoutesRefuseASessionWithoutTheIngestScope() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(robotSkinRequest(SESSION_ID, "robot-skins", "assessment.git"), response,
                new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
    }

    @Test
    void robotSkinRoutesRefuseTheSessionOfAnotherAttempt() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(robotSkinRequest(UUID.randomUUID(), "robot-skin", "assessment.ingest"), response,
                new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
    }

    @Test
    void missingGatewayIdentityReturnsProblem401() throws Exception {
        MockHttpServletRequest request = request(SESSION_ID);
        request.removeHeader(IdentityHeaders.PRINCIPAL_TYPE);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        assertThat(response.getContentAsString()).contains("session-token-invalid");
    }

    @Test
    void attemptSessionMismatchReturnsProblem403() throws Exception {
        MockHttpServletRequest request = request(UUID.randomUUID());
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("access-denied");
    }

    @Test
    void pathAttemptMustMatchGatewayAttemptIdentity() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", PRIVATE_PATH
                + "/assessment/attempts/attempt-b/submit");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES,
                "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
        request.addHeader("X-Assessment-Contract", "1.0");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("access-denied");
    }

    private MockHttpServletRequest sqlRequest(String attempt, String route, String scopes) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", PRIVATE_PATH
                + "/assessment/attempts/" + attempt + route);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES, scopes);
        request.addHeader("X-Assessment-Contract", "1.0");
        return request;
    }

    @Test
    void sqlRoutesAreFilteredAndAcceptTheAttemptOfTheSessionWithTheGitScope() throws Exception {
        for (String route : new String[] {"/sql", "/sql/run", "/sql/cancel"}) {
            MockHttpServletRequest request = sqlRequest(ATTEMPT, route, "assessment.git");

            assertThat(filter.shouldNotFilter(request)).isFalse();
            filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

            SessionPrincipal principal = (SessionPrincipal) request.getAttribute(SessionPrincipal.ATTRIBUTE);
            assertThat(principal.attemptId()).isEqualTo(ATTEMPT);
            assertThat(principal.studentId()).isEqualTo("student-a");
        }
    }

    @Test
    void sqlRoutesRefuseTheTokenOfAnotherAttempt() throws Exception {
        MockHttpServletRequest request = sqlRequest("attempt-b", "/sql/run", "assessment.git");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(request.getAttribute(SessionPrincipal.ATTRIBUTE)).isNull();
    }

    @Test
    void sqlRoutesRefuseASessionWithoutTheGitScope() throws Exception {
        MockHttpServletRequest request = sqlRequest(ATTEMPT, "/sql/run", "assessment.ingest,assessment.submit");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        assertThat(response.getContentAsString()).contains("access-denied");
    }

    @Test
    void sqlRoutesRefuseAPersonTokenThatCarriesNoAssessmentIdentity() throws Exception {
        MockHttpServletRequest request = sqlRequest(ATTEMPT, "/sql/run", "assessment.git");
        request.removeHeader(IdentityHeaders.PRINCIPAL_TYPE);
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.removeHeader(IdentityHeaders.ATTEMPT_ID);
        request.addHeader(IdentityHeaders.USER_ID, "student-a");
        request.addHeader(IdentityHeaders.USER_ROLES, "STUDENT");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(request.getAttribute(SessionPrincipal.ATTRIBUTE)).isNull();
    }

    @Test
    void doesNotFilterTheOtherAttemptRoutes() {
        assertThat(filter.shouldNotFilter(sqlRequest(ATTEMPT, "/sql/other", "assessment.git"))).isTrue();
        assertThat(filter.shouldNotFilter(sqlRequest(ATTEMPT, "/inline/result", "assessment.git"))).isTrue();
    }

    @Test
    void skipsGitProxyRoutesAndBareSessionRoutes() {
        MockHttpServletRequest git = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/git/" + SESSION_ID + "/repo.git/info/refs");
        MockHttpServletRequest bare = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/sessions/" + SESSION_ID);

        assertThat(filter.shouldNotFilter(git)).isTrue();
        assertThat(filter.shouldNotFilter(bare)).isTrue();
    }

    @Test
    void authenticatesTheTutorConversationRoute() {
        MockHttpServletRequest conversation = new MockHttpServletRequest("POST", PRIVATE_PATH
                + "/assessment/sessions/" + SESSION_ID + "/ai/conversation");

        assertThat(filter.shouldNotFilter(conversation)).isFalse();
    }

    @Test
    void authenticatesTheTutorMaterialsRoute() {
        MockHttpServletRequest materials = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/sessions/" + SESSION_ID + "/ai/materials");

        assertThat(filter.shouldNotFilter(materials)).isFalse();
    }

    @Test
    void authenticatesEveryAiRouteIncludingTheAssistantAndItsCancel() {
        for (String route : new String[] {"ai/messages", "ai/completions", "ai/completions/step-1/cancel",
                "ai/a-future-route"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", PRIVATE_PATH
                    + "/assessment/sessions/" + SESSION_ID + "/" + route);

            assertThat(filter.shouldNotFilter(request)).as(route).isFalse();
        }
    }

    @Test
    void rethrowsANonSessionRuntimeFailure() throws Exception {
        when(sessions.findById(any(UUID.class))).thenThrow(new IllegalStateException("store down"));
        MockHttpServletRequest request = request(SESSION_ID);

        assertThatThrownBy(() -> filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsAMalformedSessionPath() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/sessions//dev/ping");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES,
                "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
        request.addHeader("X-Assessment-Contract", "1.0");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("session-token-invalid");
    }

    @Test
    void rejectsANonUuidSessionId() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/sessions/not-a-uuid/dev/ping");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES,
                "assessment.ingest,assessment.git,assessment.ai,assessment.submit");
        request.addHeader("X-Assessment-Contract", "1.0");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentAsString()).contains("session-token-invalid");
    }

    @Test
    void stackLayerRouteAcceptsTheIngestScope() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", PRIVATE_PATH
                + "/assessment/sessions/" + SESSION_ID + "/stack-layer/manifest");
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(IdentityHeaders.ATTEMPT_ID, ATTEMPT);
        request.addHeader(IdentityHeaders.ASSESSMENT_SCOPES,
                "assessment.ingest");
        request.addHeader("X-Assessment-Contract", "1.0");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        SessionPrincipal principal = (SessionPrincipal) request.getAttribute(SessionPrincipal.ATTRIBUTE);
        assertThat(principal.sessionId()).isEqualTo(SESSION_ID);
    }
}
