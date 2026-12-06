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

import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Authentication on every teacher Git request. */
class TeacherGitAuthenticationFilterTest {

    private static final String PRIVATE = "/api/practical-challenge";
    private static final String CHALLENGE = "8f1d0c2e-8d0d-4a38-9c2b-71b52c5f0b4a";
    private static final String REPOSITORY = "https://github.com/org/challenge-" + CHALLENGE + "-template";
    private static final String BEARER = "opaque-bearer";

    private final TeacherGitCredentialPort credentials = mock(TeacherGitCredentialPort.class);
    private final TeacherGitChallengeAccessPort challenges = mock(TeacherGitChallengeAccessPort.class);
    private final TeacherGitActivityRecorder recorder = mock(TeacherGitActivityRecorder.class);
    private TeacherGitAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        filter = new TeacherGitAuthenticationFilter(new TeacherGitRouteValidator(PRIVATE), credentials, challenges,
                recorder);
        SecurityContextHolder.clearContext();
    }

    @Test
    void authenticatesValidBasicOnEveryEndpoint() throws Exception {
        when(credentials.authenticate(BEARER)).thenReturn(Optional.of(principal(TeacherGitAccessMode.READ_WRITE)));
        when(challenges.resolve(CHALLENGE, "professor-1")).thenReturn(Optional.of(access()));

        for (MockHttpServletRequest request : new MockHttpServletRequest[]{
                request("/info/refs", "service=git-upload-pack"),
                request("/info/refs", "service=git-receive-pack"),
                request("/git-upload-pack", null),
                request("/git-receive-pack", null)}) {
            filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
            assertThat(request.getAttribute(TeacherGitRequestContext.ATTRIBUTE))
                    .isInstanceOf(TeacherGitRequestContext.class);
        }
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting(Object::toString).containsExactly("AUTHORING_GIT");
    }

    @Test
    void refusesMissingOrMalformedBasicWithAChallenge() throws Exception {
        for (String header : new String[]{null, "Basic", "Basic !!!", "Bearer token", basic("other", BEARER)}) {
            MockHttpServletRequest request = request("/info/refs", "service=git-upload-pack");
            request.removeHeader("Authorization");
            if (header != null) {
                request.addHeader("Authorization", header);
            }
            MockHttpServletResponse response = new MockHttpServletResponse();

            filter.doFilter(request, response, new MockFilterChain());

            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getHeader("WWW-Authenticate")).contains("Basic realm=");
            assertThat(request.getAttribute(TeacherGitRequestContext.ATTRIBUTE)).isNull();
        }
        verifyNoInteractions(recorder);
    }

    @Test
    void answersNotFoundForAPathThatIsNotAnEndpointInsteadOfFailing() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("/unknown", null), response, chain);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(chain.getRequest()).isNull();
        verifyNoInteractions(credentials, recorder);
    }

    @Test
    void answersBadRequestForAnInvalidRefAdvertisementQueryInsteadOfFailing() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request("/info/refs", "service=git-upload-pack&extra=1"), response, chain);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(chain.getRequest()).isNull();
        verifyNoInteractions(credentials, recorder);
    }

    @Test
    void refusesAnUnknownExpiredOrRevokedCredential() throws Exception {
        when(credentials.authenticate(BEARER)).thenReturn(Optional.empty());

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("/git-receive-pack", null), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(recorder);
    }

    @Test
    void refusesAChallengeThatDoesNotMatchTheCredentialBinding() throws Exception {
        TeacherGitPrincipal principal = new TeacherGitPrincipal(UUID.randomUUID(), "professor-1",
                "another-challenge", "laptop", REPOSITORY, Instant.now().plusSeconds(60),
                TeacherGitAccessMode.READ_WRITE);
        when(credentials.authenticate(BEARER)).thenReturn(Optional.of(principal));

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("/git-receive-pack", null), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        verify(recorder).recordGitOperation(principal.authorizationId(), TeacherGitActivityAction.GIT_AUTHENTICATION,
                TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.WRONG_CHALLENGE);
    }

    @Test
    void refusesWhenTheChallengeIsNoLongerOwned() throws Exception {
        TeacherGitPrincipal principal = principal(TeacherGitAccessMode.READ_WRITE);
        when(credentials.authenticate(BEARER)).thenReturn(Optional.of(principal));
        when(challenges.resolve(CHALLENGE, "professor-1")).thenReturn(Optional.empty());

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("/git-receive-pack", null), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        verify(recorder).recordGitOperation(principal.authorizationId(), TeacherGitActivityAction.GIT_AUTHENTICATION,
                TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.CHALLENGE_ACCESS_DENIED);
    }

    @Test
    void refusesWhenTheRepositoryWasRebound() throws Exception {
        TeacherGitPrincipal principal = principal(TeacherGitAccessMode.READ_WRITE);
        when(credentials.authenticate(BEARER)).thenReturn(Optional.of(principal));
        when(challenges.resolve(CHALLENGE, "professor-1")).thenReturn(Optional.of(
                new TeacherGitChallengeAccess(CHALLENGE, "professor-1", "https://github.com/org/other", "other")));

        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request("/git-receive-pack", null), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
        verify(recorder).recordGitOperation(principal.authorizationId(), TeacherGitActivityAction.GIT_AUTHENTICATION,
                TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.REPOSITORY_MISMATCH);
    }

    @Test
    void readOnlyRefusesPushDiscoveryAndReceiveBeforeAnyBodyIsRead() throws Exception {
        TeacherGitPrincipal principal = principal(TeacherGitAccessMode.READ_ONLY);
        when(credentials.authenticate(BEARER)).thenReturn(Optional.of(principal));
        when(challenges.resolve(CHALLENGE, "professor-1")).thenReturn(Optional.of(access()));

        for (MockHttpServletRequest request : new MockHttpServletRequest[]{
                request("/info/refs", "service=git-receive-pack"),
                request("/git-receive-pack", null)}) {
            AtomicBoolean chainCalled = new AtomicBoolean();
            MockHttpServletResponse response = new MockHttpServletResponse();

            filter.doFilter(noBodyRead(request), response, (servletRequest, servletResponse) ->
                    chainCalled.set(true));

            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(response.getContentAsString()).doesNotContain("Basic realm=");
            assertThat(chainCalled).isFalse();
            assertThat(request.getAttribute(TeacherGitRequestContext.ATTRIBUTE)).isNull();
        }
        verify(recorder).recordGitOperation(principal.authorizationId(), TeacherGitActivityAction.GIT_DISCOVERY,
                TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.READ_ONLY);
        verify(recorder).recordGitOperation(principal.authorizationId(), TeacherGitActivityAction.GIT_WRITE,
                TeacherGitActivityOutcome.REJECTED, TeacherGitActivityReason.READ_ONLY);
    }

    @Test
    void readOnlyStillAllowsUploadDiscoveryAndFetch() throws Exception {
        when(credentials.authenticate(BEARER)).thenReturn(Optional.of(principal(TeacherGitAccessMode.READ_ONLY)));
        when(challenges.resolve(CHALLENGE, "professor-1")).thenReturn(Optional.of(access()));

        for (MockHttpServletRequest request : new MockHttpServletRequest[]{
                request("/info/refs", "service=git-upload-pack"),
                request("/git-upload-pack", null)}) {
            MockFilterChain chain = new MockFilterChain();

            filter.doFilter(request, new MockHttpServletResponse(), chain);

            TeacherGitRequestContext context = (TeacherGitRequestContext) request.getAttribute(
                    TeacherGitRequestContext.ATTRIBUTE);
            assertThat(context).isNotNull();
            assertThat(context.principal().accessMode()).isEqualTo(TeacherGitAccessMode.READ_ONLY);
            assertThat(chain.getRequest()).isNotNull();
        }
    }

    @Test
    void readWriteStillAllowsPushDiscoveryAndReceive() throws Exception {
        when(credentials.authenticate(BEARER)).thenReturn(Optional.of(principal(TeacherGitAccessMode.READ_WRITE)));
        when(challenges.resolve(CHALLENGE, "professor-1")).thenReturn(Optional.of(access()));

        for (MockHttpServletRequest request : new MockHttpServletRequest[]{
                request("/info/refs", "service=git-receive-pack"),
                request("/git-receive-pack", null)}) {
            MockFilterChain chain = new MockFilterChain();

            filter.doFilter(request, new MockHttpServletResponse(), chain);

            assertThat(chain.getRequest()).isNotNull();
        }
    }

    @Test
    void auditFailureNeverChangesTheReadOnlyRefusal() throws Exception {
        when(credentials.authenticate(BEARER)).thenReturn(Optional.of(principal(TeacherGitAccessMode.READ_ONLY)));
        when(challenges.resolve(CHALLENGE, "professor-1")).thenReturn(Optional.of(access()));
        doThrow(new IllegalStateException("audit store down")).when(recorder)
                .recordGitOperation(any(), any(), any(), any());
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request("/git-receive-pack", null), response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(403);
    }

    @Test
    void doesNotFilterTheCredentialAuthoringRoute() {
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("POST",
                PRIVATE + "/challenges/" + CHALLENGE + "/git-local/authorizations"))).isTrue();
    }

    private static TeacherGitPrincipal principal(TeacherGitAccessMode accessMode) {
        return new TeacherGitPrincipal(UUID.randomUUID(), "professor-1", CHALLENGE, "laptop", REPOSITORY,
                Instant.now().plusSeconds(60), accessMode);
    }

    private static TeacherGitChallengeAccess access() {
        return new TeacherGitChallengeAccess(CHALLENGE, "professor-1", REPOSITORY,
                "challenge-" + CHALLENGE + "-template");
    }

    private static MockHttpServletRequest request(String endpoint, String query) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET",
                PRIVATE + "/challenges/" + CHALLENGE + "/git-local/repository.git" + endpoint);
        request.setQueryString(query);
        request.addHeader("Authorization", basic(TeacherGitAuthenticationFilter.USERNAME, BEARER));
        if (endpoint.endsWith("git-upload-pack") || endpoint.endsWith("git-receive-pack")) {
            request.setMethod("POST");
        }
        return request;
    }

    private static HttpServletRequest noBodyRead(MockHttpServletRequest request) {
        return new HttpServletRequestWrapper(request) {
            @Override
            public ServletInputStream getInputStream() {
                throw new AssertionError("The request body must not be read");
            }

            @Override
            public java.io.BufferedReader getReader() {
                throw new AssertionError("The request body must not be read");
            }
        };
    }

    private static String basic(String user, String secret) {
        return "Basic " + Base64.getEncoder().encodeToString((user + ":" + secret)
                .getBytes(StandardCharsets.UTF_8));
    }
}
