package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushDelta;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Provider comparison facts used by Git evidence correlation. */
class GitHubGitPushComparisonAdapterTest {

    private static final String REPOSITORY_ID = "Acme/attempt-repo";
    private static final String COURSE_COHORT_ID = "cohort-1";
    private static final String INSTALLATION_TOKEN = "installation-token-secret";

    @RegisterExtension
    static WireMockExtension wireMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort())
            .build();

    private GitHubGitPushComparisonAdapter adapter;
    private CourseGitConfigPort courseConfigs;

    @BeforeEach
    void buildsAdapter() {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setRequestTimeoutMs(1000);
        properties.getGithub().setBaseUrl(wireMock.baseUrl());
        courseConfigs = mock(CourseGitConfigPort.class);
        when(courseConfigs.findByCohortId(COURSE_COHORT_ID)).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.GITHUB, "Acme", wireMock.baseUrl())));
        GitHubInstallationTokenProvider tokens = mock(GitHubInstallationTokenProvider.class);
        when(tokens.scopedInstallationToken(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.eq("Acme"), org.mockito.ArgumentMatchers.eq("attempt-repo")))
                .thenReturn(INSTALLATION_TOKEN);
        adapter = new GitHubGitPushComparisonAdapter(RestClient.builder(), properties, courseConfigs, tokens);
    }

    @Test
    void retainsPerFileDeltasForADirectComparison() {
        GitPushDelta delta = GitHubGitPushComparisonAdapter.deltaOf(
                new GitHubGitPushComparisonAdapter.CompareResponse("ahead", 2,
                        List.of(new GitHubGitPushComparisonAdapter.CompareFile("src/A.java", 3, 1),
                                new GitHubGitPushComparisonAdapter.CompareFile("src/B.java", 2, 0))));

        assertThat(delta.complete()).isTrue();
        assertThat(delta.addedLines()).isEqualTo(5);
        assertThat(delta.removedLines()).isEqualTo(1);
        assertThat(delta.fileDeltas()).containsExactly(
                new GitPushDelta.FileDelta("src/A.java", 3, 1),
                new GitPushDelta.FileDelta("src/B.java", 2, 0));
    }

    @Test
    void neverTreatsADivergedComparisonAsACompletePushDiff() {
        GitPushDelta delta = GitHubGitPushComparisonAdapter.deltaOf(
                new GitHubGitPushComparisonAdapter.CompareResponse("diverged", 1,
                        List.of(new GitHubGitPushComparisonAdapter.CompareFile("src/A.java", 3, 1))));

        assertThat(delta.complete()).isFalse();
    }

    @Test
    void returnsEmptyForAnAbsentMainRefUsingOptionalGetWithoutLeakingTheToken() {
        wireMock.stubFor(get(urlEqualTo("/repos/Acme/attempt-repo/git/ref/heads/main"))
                .willReturn(aResponse().withStatus(404).withBody("missing")));

        assertThat(adapter.readMainHead(REPOSITORY_ID, COURSE_COHORT_ID)).isEmpty();

        wireMock.verify(getRequestedFor(urlEqualTo("/repos/Acme/attempt-repo/git/ref/heads/main"))
                .withHeader("Authorization", equalTo("Bearer " + INSTALLATION_TOKEN)));
        assertThat(wireMock.getAllServeEvents().getFirst().getRequest().getBodyAsString())
                .doesNotContain(INSTALLATION_TOKEN);
    }

    @Test
    void returnsEmptyWhenTheOptionalMainRefResponseHasNoBody() {
        wireMock.stubFor(get(urlEqualTo("/repos/Acme/attempt-repo/git/ref/heads/main"))
                .willReturn(aResponse().withStatus(200).withBody("null")));

        assertThat(adapter.readMainHead(REPOSITORY_ID, COURSE_COHORT_ID)).isEmpty();
    }

    @Test
    void workspaceFailureStillReturnsAnUnavailableHead() {
        when(courseConfigs.findByCohortId(COURSE_COHORT_ID)).thenReturn(Optional.empty());
        assertThat(adapter.readMainHead(REPOSITORY_ID, COURSE_COHORT_ID)).isEmpty();
    }

    @Test
    void httpFailureStillReturnsAnUnavailableHead() {
        wireMock.stubFor(get(urlEqualTo("/repos/Acme/attempt-repo/git/ref/heads/main"))
                .willReturn(aResponse().withStatus(500)));
        assertThat(adapter.readMainHead(REPOSITORY_ID, COURSE_COHORT_ID)).isEmpty();
    }

    @Test
    void readsTheProviderComparisonWithTheScopedToken() {
        wireMock.stubFor(get(urlPathMatching("/repos/Acme/attempt-repo/compare/.*"))
                .willReturn(okJson("{\"status\":\"ahead\",\"total_commits\":1,"
                        + "\"files\":[{\"filename\":\"src/A.java\",\"additions\":2,\"deletions\":1}]}")));

        GitPushDelta delta = adapter.compare(REPOSITORY_ID, COURSE_COHORT_ID, "old-sha", "new-sha");

        assertThat(delta.commitCount()).isEqualTo(1);
        assertThat(delta.addedLines()).isEqualTo(2);
        assertThat(delta.removedLines()).isEqualTo(1);
        assertThat(delta.complete()).isTrue();
        wireMock.verify(getRequestedFor(urlPathMatching("/repos/Acme/attempt-repo/compare/.*"))
                .withHeader("Authorization", equalTo("Bearer " + INSTALLATION_TOKEN)));
    }

    @Test
    void failsTheComparisonWhenTheCohortConfigurationIsUnknown() {
        when(courseConfigs.findByCohortId(COURSE_COHORT_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adapter.compare(REPOSITORY_ID, COURSE_COHORT_ID, "old-sha", "new-sha"))
                .isInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void treatsAMissingFilePageAsAnEmptyDirectComparison() {
        GitPushDelta delta = GitHubGitPushComparisonAdapter.deltaOf(
                new GitHubGitPushComparisonAdapter.CompareResponse("identical", 0, null));

        assertThat(delta.addedLines()).isZero();
        assertThat(delta.removedLines()).isZero();
        assertThat(delta.complete()).isTrue();
    }

    @Test
    void neverTreatsAFullComparePageAsComplete() {
        List<GitHubGitPushComparisonAdapter.CompareFile> files = java.util.stream.IntStream.range(0, 300)
                .mapToObj(index -> new GitHubGitPushComparisonAdapter.CompareFile("src/F" + index + ".java", 1, 1))
                .toList();

        GitPushDelta delta = GitHubGitPushComparisonAdapter.deltaOf(
                new GitHubGitPushComparisonAdapter.CompareResponse("ahead", 5, files));

        assertThat(delta.complete()).isFalse();
    }
}
