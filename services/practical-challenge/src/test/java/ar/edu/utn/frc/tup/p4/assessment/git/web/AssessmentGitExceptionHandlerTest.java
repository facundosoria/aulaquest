package ar.edu.utn.frc.tup.p4.assessment.git.web;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;

import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** The advice and the filter answer a Git refusal with the same coded body. */
class AssessmentGitExceptionHandlerTest {

    private final AssessmentGitExceptionHandler handler = new AssessmentGitExceptionHandler();

    @Test
    void answersWithTheCodeAndTheLegacySlugOfTheFailure() {
        ResponseEntity<ErrorApi> response = handler.refusal(new GitProxyException(GitProxyFailure.PACK_TOO_LARGE,
                "The pack exceeds the configured maximum"));

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_GIT_PACK_TOO_LARGE");
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/pack-too-large");
        assertThat(response.getBody().getParams()).isEmpty();
    }

    @Test
    void aWorkspaceBeingPreparedIsARetryable503WithTheContractHint() {
        ResponseEntity<ErrorApi> response = handler.refusal(
                new GitProxyException(GitProxyFailure.WORKSPACE_PROVISIONING));

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("3");
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_WORKSPACE_PROVISIONING");
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/workspace-provisioning");
        assertThat(response.getBody().getRetryAfterSeconds()).isEqualTo(3L);
    }

    @Test
    void aFailedWorkspaceIsA409WithoutARetryHint() {
        ResponseEntity<ErrorApi> response = handler.refusal(new GitProxyException(GitProxyFailure.WORKSPACE_FAILED));

        assertThat(response.getStatusCode().value()).isEqualTo(409);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_WORKSPACE_FAILED");
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/workspace-failed");
    }

    @Test
    void marksTheGitProviderAndShowsOnlyTheSafeMessageOfAnUpstreamFailure() {
        ErrorApi body = handler.refusal(new GitProxyException(GitProxyFailure.UPSTREAM_ERROR,
                "The upstream Git provider refused the request", new IllegalStateException("token=secret"))).getBody();

        assertThat(body.getCode()).isEqualTo("BAD_GATEWAY");
        assertThat(body.getParams()).containsEntry("dependency", "git-provider");
        assertThat(body.getDetail()).isEqualTo("The upstream Git provider refused the request")
                .doesNotContain("secret");
    }

    @Test
    void theFilterWritesTheSameBodyAndKeepsNoStore() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        GitProxyException failure = new GitProxyException(GitProxyFailure.EVIDENCE_BACKEND_UNAVAILABLE);

        GitProblems.write(response, failure, JsonMapper.builder().build());

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(response.getContentAsString())
                .contains("\"code\":\"PRACTICAL_EVIDENCE_BACKEND_UNAVAILABLE\"")
                .contains("https://tpi.utn.frc/errors/assessment-disabled");
    }

    @Test
    void theFilterAlsoWritesTheProvisioningRetryHint() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        GitProblems.write(response, new GitProxyException(GitProxyFailure.WORKSPACE_PROVISIONING),
                JsonMapper.builder().build());

        assertThat(response.getStatus()).isEqualTo(503);
        assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("3");
        assertThat(response.getContentAsString())
                .contains("\"code\":\"PRACTICAL_WORKSPACE_PROVISIONING\"")
                .contains("https://tpi.utn.frc/errors/workspace-provisioning");
    }
}
