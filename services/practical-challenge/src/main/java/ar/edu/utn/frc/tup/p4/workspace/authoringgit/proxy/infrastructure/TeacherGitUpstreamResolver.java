package ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.infrastructure;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitAccessException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.proxy.application.TeacherGitUpstreamRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Resolves the exact upstream repository of the challenge from server-side
 * state: the stored challenge repository (which must match the credential's
 * issuance binding), the course Git configuration and a repository-scoped
 * GitHub App token. The client never supplies a repository or a credential.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class TeacherGitUpstreamResolver {

    /** User name GitHub expects for an installation token over HTTPS. */
    private static final String TOKEN_USER = "x-access-token";

    /** Prefix of the Basic authorization value. */
    private static final String BASIC_PREFIX = "Basic ";

    /** Separator of the Basic user and secret. */
    private static final String BASIC_SEPARATOR = ":";

    /** Suffix of a clonable repository URL. */
    private static final String GIT_SUFFIX = ".git";

    /** Challenges of the platform. */
    private final PracticalChallengeJpaRepository challenges;

    /** Institutional template Git configuration owned by Backoffice. */
    private final OrganizationGitRepositoryConfigPort organizationGitRepositoryConfig;

    /** Mints the server-side repository-scoped installation token. */
    private final GitHubInstallationTokenProvider tokenProvider;

    /** Refuses a challenge whose template repository does not exist yet. */
    private final ChallengeProvisioningGuard provisioningGuard;

    /** Teacher Git configuration with the upstream base URL. */
    private final TeacherGitProperties properties;

    /**
     * Creates the resolver.
     * @param challengeRepository challenge rows
     * @param organizationGitRepositoryConfigPort institutional template Git configuration source
     * @param installationTokenProvider server-side token provider
     * @param guard challenge readiness guard
     * @param gitProperties teacher Git configuration
     */
    public TeacherGitUpstreamResolver(PracticalChallengeJpaRepository challengeRepository,
            OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort,
            GitHubInstallationTokenProvider installationTokenProvider,
            ChallengeProvisioningGuard guard, TeacherGitProperties gitProperties) {
        this.challenges = challengeRepository;
        this.organizationGitRepositoryConfig = organizationGitRepositoryConfigPort;
        this.tokenProvider = installationTokenProvider;
        this.provisioningGuard = guard;
        this.properties = gitProperties;
    }

    /**
     * Resolves the canonical upstream repository of a challenge.
     * @param challengeId challenge id
     * @param canonicalRepositoryUrl repository binding of the credential
     * @return the canonical repository and the server-side Basic credential
     * @throws TeacherGitAccessException when the challenge or repository is not usable
     */
    public TeacherGitUpstreamRepository resolve(String challengeId, String canonicalRepositoryUrl) {
        PracticalChallengeEntity challenge = challenges.findById(challengeId)
                .orElseThrow(() -> new TeacherGitAccessException("The challenge does not exist"));
        provisioningGuard.requireReady(challenge);
        String storedRepository = challenge.getRepositoryUrl();
        if (storedRepository == null || storedRepository.isBlank()
                || !sameRepository(storedRepository, canonicalRepositoryUrl)) {
            throw new TeacherGitAccessException("The credential is not bound to the challenge repository");
        }
        RepositorySlug slug = slugOf(storedRepository);
        GitCourseConfig courseConfig = organizationGitRepositoryConfig
                .resolve(challenge.getOrganizationId()).asCourseConfig();
        String token = tokenOf(courseConfig, slug);
        return new TeacherGitUpstreamRepository(upstreamUrl(slug), basicAuthorization(token));
    }

    private static boolean sameRepository(String stored, String canonical) {
        try {
            RepositorySlug left = RepositorySlug.of(stored);
            RepositorySlug right = RepositorySlug.of(canonical);
            return left.owner().equalsIgnoreCase(right.owner()) && left.name().equalsIgnoreCase(right.name());
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    private static RepositorySlug slugOf(String repository) {
        try {
            return RepositorySlug.of(repository);
        } catch (RuntimeException invalid) {
            throw new TeacherGitAccessException("The challenge repository is not addressable");
        }
    }

    private String tokenOf(GitCourseConfig courseConfig, RepositorySlug slug) {
        try {
            return tokenProvider.scopedInstallationToken(courseConfig, slug.owner(), slug.name());
        } catch (RuntimeException unavailable) {
            throw new TeacherGitAccessException("The upstream Git credential is not available");
        }
    }

    private String upstreamUrl(RepositorySlug slug) {
        String base = properties.upstreamBaseUrl();
        int end = base.length();
        while (end > 0 && base.charAt(end - 1) == '/') {
            end--;
        }
        return base.substring(0, end) + "/" + slug.owner() + "/" + slug.name() + GIT_SUFFIX;
    }

    private static String basicAuthorization(String token) {
        String raw = TOKEN_USER + BASIC_SEPARATOR + token;
        return BASIC_PREFIX + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }
}
