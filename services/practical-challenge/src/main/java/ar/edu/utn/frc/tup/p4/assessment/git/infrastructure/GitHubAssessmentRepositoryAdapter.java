package ar.edu.utn.frc.tup.p4.assessment.git.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.git.domain.AssessmentRepositoryPort;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyException;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitProxyFailure;
import ar.edu.utn.frc.tup.p4.assessment.git.domain.GitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

/**
 * Resolves the upstream repository of an attempt from trusted state (GIT-002): the
 * attempt row names its repository URL and its cohort, the cohort names the course
 * Git configuration, and the GitHub App installation token is minted server-side.
 * The client never supplies the repository, the organization or the credential.
 * Defence in depth: a workspace attempt is only served when its READY state is
 * backed by the immutable, provider-verified template binding that the
 * provisioning writes in the same transaction, so a row that is READY without
 * that binding (a bug, a manual edit) is refused instead of proxied.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public class GitHubAssessmentRepositoryAdapter implements AssessmentRepositoryPort {

    /** Repository segment that closes the upstream URL. */
    private static final String GIT_SUFFIX = ".git";

    /** User name GitHub expects when an installation token is used over HTTPS. */
    private static final String TOKEN_USER = "x-access-token";

    /** Prefix of the HTTP Basic authorization header. */
    private static final String BASIC_PREFIX = "Basic ";

    /** Separator of the Basic user and secret. */
    private static final String BASIC_SEPARATOR = ":";

    /** Attempts of the students. */
    private final AttemptJpaRepository attempts;

    /** Immutable, provider-verified template bindings by attempt. */
    private final AttemptTemplateBindingJpaRepository bindings;

    /** Per-cohort Git configuration. */
    private final CourseGitConfigPort courseGitConfig;

    /** Mints the server-side installation token. */
    private final GitHubInstallationTokenProvider tokenProvider;

    /** Proxy configuration with the upstream base URL. */
    private final AssessmentGitProperties properties;

    /**
     * Creates the adapter.
     * @param attemptRepository attempts of the students
     * @param bindingRepository immutable, provider-verified template bindings
     * @param courseGitConfigPort per-cohort Git configuration
     * @param installationTokenProvider GitHub App installation token provider
     * @param gitProperties proxy configuration
     */
    public GitHubAssessmentRepositoryAdapter(AttemptJpaRepository attemptRepository,
            AttemptTemplateBindingJpaRepository bindingRepository, CourseGitConfigPort courseGitConfigPort,
            GitHubInstallationTokenProvider installationTokenProvider, AssessmentGitProperties gitProperties) {
        this.attempts = attemptRepository;
        this.bindings = bindingRepository;
        this.courseGitConfig = courseGitConfigPort;
        this.tokenProvider = installationTokenProvider;
        this.properties = gitProperties;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<GitUpstreamRepository> resolve(String attemptId) {
        AttemptEntity attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new GitProxyException(GitProxyFailure.ATTEMPT_NOT_ACTIVE,
                        "The attempt is not in progress"));
        return resolve(attempt);
    }

    private Optional<GitUpstreamRepository> resolve(AttemptEntity attempt) {
        ProvisioningStatus provisioning = attempt.getProvisioningStatus();
        if (provisioning == ProvisioningStatus.PROVISIONING) {
            throw new GitProxyException(GitProxyFailure.WORKSPACE_PROVISIONING,
                    "The student workspace is still being prepared");
        }
        if (provisioning == ProvisioningStatus.FAILED) {
            throw new GitProxyException(GitProxyFailure.WORKSPACE_FAILED,
                    "The student workspace could not be prepared; start the attempt again");
        }
        String repositoryUrl = attempt.getRepositoryUrl();
        if (repositoryUrl == null || repositoryUrl.isBlank()) {
            throw new GitProxyException(GitProxyFailure.NOT_CONFIGURED,
                    "The attempt has no Git repository configured");
        }
        if (attempt.getPracticalChallenge() == null || attempt.getPracticalChallenge().getId() == null
                || attempt.getStudentId() == null || attempt.getStudentId().isBlank()
                || attempt.getStudentLegajo() == null || attempt.getStudentLegajo().isBlank()
                || attempt.getAuthorLogin() == null || attempt.getAuthorLogin().isBlank()
                || attempt.getAuthorEmail() == null || attempt.getAuthorEmail().isBlank()
                || !isIsolatedAttemptRepository(attempt, repositoryUrl)) {
            throw new GitProxyException(GitProxyFailure.ATTEMPT_NOT_ACTIVE,
                    "The legacy attempt is available for evidence only");
        }
        if (!ar.edu.utn.frc.tup.p4.enums.AttemptStatus.IN_PROGRESS.equals(attempt.getStatus())) {
            throw new GitProxyException(GitProxyFailure.ATTEMPT_NOT_ACTIVE,
                    "The attempt is not in progress");
        }
        if (!bindings.existsById(attempt.getId())) {
            throw new GitProxyException(GitProxyFailure.ATTEMPT_NOT_ACTIVE,
                    "The attempt workspace has no verified template binding");
        }
        GitCourseConfig courseConfig = courseConfigOf(attempt);
        RepositorySlug slug = slugOf(repositoryUrl);
        String token = installationToken(courseConfig, slug);
        String gitUrl = upstreamBase() + "/" + slug.owner() + "/" + slug.name() + GIT_SUFFIX;
        return Optional.of(new GitUpstreamRepository(gitUrl, basicAuthorization(token)));
    }

    private static boolean isIsolatedAttemptRepository(AttemptEntity attempt, String repositoryUrl) {
        try {
            if (attempt.getRepositoryName() == null || attempt.getAttemptOrdinal() == null) {
                return false;
            }
            String templateSlug = attempt.getPracticalChallenge().getRepositorySlug();
            AttemptRepositoryName expected = AttemptRepositoryName.of(templateSlug, attempt.getStudentLegajo(),
                    attempt.getAttemptOrdinal());
            String upstreamName = RepositorySlug.of(repositoryUrl).name();
            return expected.name().equalsIgnoreCase(upstreamName)
                    && expected.name().equalsIgnoreCase(attempt.getRepositoryName());
        } catch (RuntimeException invalidRepository) {
            return false;
        }
    }

    private GitCourseConfig courseConfigOf(AttemptEntity attempt) {
        String cohortId = attempt.getCourseCohortId();
        if (cohortId == null || cohortId.isBlank()) {
            throw new GitProxyException(GitProxyFailure.NOT_CONFIGURED,
                    "The attempt has no course cohort configured");
        }
        return courseGitConfig.findByCohortId(cohortId)
                .orElseThrow(() -> new GitProxyException(GitProxyFailure.NOT_CONFIGURED,
                        "The course cohort Git configuration is not available"));
    }

    private static RepositorySlug slugOf(String repositoryUrl) {
        try {
            return RepositorySlug.of(repositoryUrl);
        } catch (RuntimeException unparsable) {
            throw new GitProxyException(GitProxyFailure.NOT_CONFIGURED,
                    "The repository of the attempt is not addressable");
        }
    }

    private String installationToken(GitCourseConfig courseConfig, RepositorySlug slug) {
        try {
            return tokenProvider.scopedInstallationToken(courseConfig, slug.owner(), slug.name());
        } catch (WorkspaceNotConfiguredException notConfigured) {
            throw new GitProxyException(GitProxyFailure.NOT_CONFIGURED,
                    "The GitHub App credential is not configured");
        } catch (RuntimeException providerFailure) {
            throw new GitProxyException(GitProxyFailure.UPSTREAM_ERROR,
                    "The GitHub App credential could not be minted");
        }
    }

    private String upstreamBase() {
        String base = properties.upstreamBaseUrl();
        int end = base.length();
        while (end > 0 && base.charAt(end - 1) == '/') {
            end--;
        }
        return base.substring(0, end);
    }

    private static String basicAuthorization(String token) {
        String raw = TOKEN_USER + BASIC_SEPARATOR + token;
        return BASIC_PREFIX + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
