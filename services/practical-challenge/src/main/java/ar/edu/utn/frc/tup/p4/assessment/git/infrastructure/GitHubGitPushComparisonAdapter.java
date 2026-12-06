package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushComparisonPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitPushDelta;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.AbstractRestGitClient;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Optional;

/** GitHub Compare implementation of the attested push diff facts. */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class GitHubGitPushComparisonAdapter extends AbstractRestGitClient implements GitPushComparisonPort {

    /** GitHub's maximum number of files in one compare response. */
    private static final int MAX_COMPARE_FILES = 300;

    /** Compare endpoint. */
    private static final String COMPARE_PATH = "/repos/{owner}/{repo}/compare/{base}...{head}";

    /** Response type token. */
    private static final ParameterizedTypeReference<CompareResponse> RESPONSE_TYPE =
            new ParameterizedTypeReference<>() { };

    /** Course-owned Git settings. */
    private final CourseGitConfigPort courseGitConfig;

    /** Repository-scoped installation credentials. */
    private final GitHubInstallationTokenProvider tokens;

    /**
     * Creates the comparison adapter.
     * @param clientBuilder shared HTTP client builder
     * @param gitProperties workspace Git settings
     * @param courseGitConfigPort course Git settings
     * @param tokenProvider GitHub App installation token provider
     */
    public GitHubGitPushComparisonAdapter(RestClient.Builder clientBuilder,
            WorkspaceGitProperties gitProperties, CourseGitConfigPort courseGitConfigPort,
            GitHubInstallationTokenProvider tokenProvider) {
        super(clientBuilder, gitProperties, gitProperties.getGithub().getBaseUrl());
        this.courseGitConfig = courseGitConfigPort;
        this.tokens = tokenProvider;
    }

    @Override
    public GitPushDelta compare(String repositoryId, String courseCohortId, String oldSha, String newSha) {
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        GitCourseConfig course = courseGitConfig.findByCohortId(courseCohortId)
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The course cohort Git configuration is not available"));
        String token = tokens.scopedInstallationToken(course, slug.owner(), slug.name());
        CompareResponse response = get(COMPARE_PATH, token, RESPONSE_TYPE,
                slug.owner(), slug.name(), oldSha, newSha);
        return deltaOf(response);
    }

    @Override
    public Optional<String> readMainHead(String repositoryId, String courseCohortId) {
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        try {
            GitCourseConfig course = courseGitConfig.findByCohortId(courseCohortId)
                    .orElseThrow(() -> new WorkspaceNotConfiguredException(
                            "The course cohort Git configuration is not available"));
            String token = tokens.scopedInstallationToken(course, slug.owner(), slug.name());
            Optional<RefResponse> response = getOptional("/repos/{owner}/{repo}/git/ref/heads/main", token,
                    new ParameterizedTypeReference<>() { }, slug.owner(), slug.name());
            return response.map(RefResponse::object).filter(java.util.Objects::nonNull)
                    .map(RefObject::sha);
        } catch (org.springframework.web.client.RestClientException
                | ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException unavailable) {
            return Optional.empty();
        }
    }

    static GitPushDelta deltaOf(CompareResponse response) {
        List<CompareFile> files = response.files() == null ? List.of() : response.files();
        long added = 0;
        long removed = 0;
        for (CompareFile file : files) {
            added = Math.addExact(added, file.additions());
            removed = Math.addExact(removed, file.deletions());
        }
        List<GitPushDelta.FileDelta> fileDeltas = files.stream()
                .map(file -> new GitPushDelta.FileDelta(file.filename(), file.additions(), file.deletions()))
                .toList();
        boolean directComparison = "ahead".equals(response.status()) || "identical".equals(response.status());
        return new GitPushDelta(response.totalCommits(),
                files.stream().map(CompareFile::filename).toList(), fileDeltas, added, removed,
                directComparison && files.size() < MAX_COMPARE_FILES);
    }

    /**
     * GitHub compare response fields used by assessment evidence.
     * @param status relationship of the compared heads
     * @param totalCommits number of commits introduced by the head
     * @param files changed-file page returned by GitHub
     */
    record CompareResponse(String status, @JsonProperty("total_commits") long totalCommits,
            List<CompareFile> files) {
    }

    /**
     * One changed file returned by GitHub Compare.
     * @param filename repository-relative path
     * @param additions added lines
     * @param deletions removed lines
     */
    record CompareFile(String filename, long additions, long deletions) {
    }

    record RefResponse(RefObject object) {
    }

    record RefObject(String sha) {
    }
}
