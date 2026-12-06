package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.application.GitForwardCommand;
import ar.edu.utn.frc.tup.p4.assessment.git.application.GitForwardResult;
import ar.edu.utn.frc.tup.p4.assessment.git.application.GitProxyService;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitService;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitSmartRequest;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.support.SessionPropertiesFixture;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The Git proxy controller and the CON-600 answer of a refusal. */
class AssessmentGitControllerTest {

    private static final UUID SESSION = UUID.randomUUID();

    private final GitProxyService service = mock(GitProxyService.class);

    private final AssessmentProperties properties = new AssessmentProperties(java.time.Duration.ofMinutes(5),
            "tpi-assessment", "env:test", 10, java.time.Duration.ofHours(1),
            new AssessmentProperties.Mock(false, java.util.Set.of(), java.time.Duration.ofHours(2)),
            SessionPropertiesFixture.defaults());
    private final AssessmentGitController controller = new AssessmentGitController(service,
            new ContractVersionPolicy(properties));

    private GitSessionContext context() {
        return new GitSessionContext(SESSION, "attempt-1", "student-1",
                new GitSmartRequest(SESSION, GitService.UPLOAD_PACK), null);
    }

    private MockHttpServletRequest request(String method) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/practical-challenge/assessment/git/"
                + SESSION + "/repo.git/git-upload-pack");
        request.setAttribute(GitSessionContext.ATTRIBUTE, context());
        request.addHeader("X-Assessment-Contract", "1.0");
        return request;
    }

    @Test
    void relaysTheUpstreamAnswerToTheClient() throws Exception {
        when(service.forward(any())).thenReturn(new GitForwardResult(200, "application/x-git-upload-pack-result",
                new ByteArrayInputStream("pack-bytes".getBytes(StandardCharsets.UTF_8))));
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.proxy(request("GET"), response);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getContentType()).isEqualTo("application/x-git-upload-pack-result");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getContentAsByteArray()).isEqualTo("pack-bytes".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void relaysAPostBodyAsAStream() throws Exception {
        org.mockito.ArgumentCaptor<GitForwardCommand> captured =
                org.mockito.ArgumentCaptor.forClass(GitForwardCommand.class);
        when(service.forward(captured.capture())).thenReturn(new GitForwardResult(200, null,
                new ByteArrayInputStream(new byte[0])));
        MockHttpServletRequest request = request("POST");
        request.setContent("push-body".getBytes(StandardCharsets.UTF_8));

        controller.proxy(request, new MockHttpServletResponse());

        assertThat(captured.getValue().body().readAllBytes()).isEqualTo("push-body".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void refusesAnUnauthenticatedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/practical-challenge/assessment/git/x");

        assertThatThrownBy(() -> controller.proxy(request, new MockHttpServletResponse()))
                .isInstanceOf(GitProxyException.class)
                .satisfies(error -> assertThat(((GitProxyException) error).failure())
                        .isEqualTo(GitProxyFailure.AUTHENTICATION_REQUIRED));
    }

    @Test
    void mapsARefusalToProblemJsonWithoutAChallengeThatInvitesBasicAuthentication() {
        AssessmentGitExceptionHandler handler = new AssessmentGitExceptionHandler();

        ResponseEntity<ErrorApi> unauthorized = handler.refusal(
                new GitProxyException(GitProxyFailure.AUTHENTICATION_REQUIRED, "no token"));
        assertThat(unauthorized.getStatusCode().value()).isEqualTo(401);
        assertThat(unauthorized.getHeaders().getFirst("WWW-Authenticate")).isNull();

        ResponseEntity<ErrorApi> disabled = handler.refusal(
                new GitProxyException(GitProxyFailure.ASSESSMENT_DISABLED, "off"));
        assertThat(disabled.getStatusCode().value()).isEqualTo(503);
        assertThat(disabled.getBody().getType()).endsWith("/assessment-disabled");
        assertThat(disabled.getBody().getMessage()).isEqualTo("off");

        ResponseEntity<ErrorApi> tooLarge = handler.refusal(new GitProxyException(GitProxyFailure.PACK_TOO_LARGE));
        assertThat(tooLarge.getStatusCode().value()).isEqualTo(413);

        ResponseEntity<ErrorApi> noEvidence = handler.refusal(
                new GitProxyException(GitProxyFailure.EVIDENCE_BACKEND_UNAVAILABLE, "no durable backend"));
        assertThat(noEvidence.getStatusCode().value()).isEqualTo(503);
        assertThat(noEvidence.getBody().getType()).endsWith("/assessment-disabled");
    }
}
