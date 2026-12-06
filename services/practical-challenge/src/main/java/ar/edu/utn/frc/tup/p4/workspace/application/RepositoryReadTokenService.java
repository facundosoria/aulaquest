package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.regrade.infrastructure.AttemptRegradeRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubTokenScopeException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryInoperableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.PreviewSnapshotAuthorizationQuery;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github.GitHubInstallationTokenProvider;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Authorizes and mints a read-only GitHub App installation token for one
 * persisted resource. The caller only names an {@code owner/name} repository;
 * the service resolves the trusted resource from the database and from the
 * authorized configuration source (Courses for an attempt cohort, Backoffice
 * for an institutional template, and Courses for a persisted regrade snapshot), then
 * compares the provider, host and canonical repository path. It never trusts an
 * organization, owner or cohort supplied by the caller.
 *
 * <p>The read token is always {@code contents:read} for exactly one repository.
 * Unknown resources, an installed organization that does not register the
 * repository, placeholder or failed provisioning rows, a disabled cohort, an
 * absent institutional integration and an ambiguous resource all fail closed.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.TooManyMethods", "PMD.CyclomaticComplexity",
        "PMD.NPathComplexity", "PMD.CognitiveComplexity", "PMD.AvoidCatchingGenericException",
        "PMD.PreserveStackTrace", "PMD.ExcessiveImports"})
public class RepositoryReadTokenService {

    /** Maximum number of candidates considered for one resource table. */
    private static final int MAX_CANDIDATES = 50;

    /** Maximum number of persisted resources that may authorize one token. */
    private static final int MAX_AUTHORIZED_SOURCES = 1;

    /** Number of persisted organizations that may authorize one token. */
    private static final int SINGLE_ORGANIZATION = 1;

    /** Maximum length of a GitHub owner login. */
    private static final int MAX_OWNER_LENGTH = 39;

    /** Maximum length of a GitHub repository name. */
    private static final int MAX_REPOSITORY_LENGTH = 100;

    /** Characters accepted in one owner or repository segment. */
    private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9._-]+");

    /** Escape character declared by the repository candidate queries. */
    private static final char LIKE_ESCAPE = '!';

    /** Host of the public GitHub API. */
    private static final String GITHUB_API_HOST = "api.github.com";

    /** Host of the public GitHub web UI. */
    private static final String GITHUB_WEB_HOST = "github.com";

    /** Default HTTPS port. */
    private static final int HTTPS_PORT = 443;

    /** Default HTTP port. */
    private static final int HTTP_PORT = 80;

    /** Message of a malformed repository full name. */
    private static final String INVALID_MESSAGE = "The repository must be the owner/name full name";

    /** Message of a repository that is not a registered resource. */
    private static final String DENIED_MESSAGE =
            "The repository is not a registered resource authorized for read tokens";

    /** Message of a repository that matches more than one registered resource. */
    private static final String AMBIGUOUS_MESSAGE =
            "The repository matches more than one registered resource";

    /** Message of an unverifiable cohort configuration. */
    private static final String COHORT_MESSAGE =
            "The cohort Git configuration does not authorize the repository";

    /** Message of an absent or inoperable institutional template integration. */
    private static final String ORGANIZATION_MESSAGE =
            "There is no operable institutional template Git repository configuration";

    /** Message of an unavailable institutional template integration. */
    private static final String ORGANIZATION_UNAVAILABLE_MESSAGE =
            "The institutional template Git repository configuration is unavailable";

    /** Logger that never records a token or a credential. */
    private static final Logger LOG = LoggerFactory.getLogger(RepositoryReadTokenService.class);

    /** Persistence of the attempts whose repositories may be read. */
    private final AttemptJpaRepository attempts;

    /** Persistence of the challenge templates whose repositories may be read. */
    private final PracticalChallengeJpaRepository challenges;

    /** Persistence of the regrade snapshots, absent when the regrade flow is disabled. */
    private final Optional<AttemptRegradeRepository> regrades;

    /** Trusted cohort configuration source. */
    private final CourseGitConfigPort courseGitConfigPort;

    /** Trusted institutional template configuration source, absent when not wired. */
    private final Optional<OrganizationGitRepositoryConfigPort> organizationGitRepositoryConfigPort;

    /** Exact persisted preview snapshot registration. */
    private final PreviewSnapshotAuthorizationQuery previewSnapshots;

    /** Minter of the provider token, owned by the provider module. */
    private final GitHubInstallationTokenProvider tokenProvider;

    /**
     * Mints a read-only token for the one persisted resource that exactly owns
     * the requested repository.
     * @param repository the requested {@code owner/name} repository
     * @return the token and the instant it stops being usable
     * @throws InvalidWorkspacePathException when the repository is malformed
     * @throws GitHubTokenScopeException when no persisted resource authorizes it
     * @throws ProviderTransientException when the institutional integration is unavailable
     */
    @Transactional(readOnly = true)
    public GitHubInstallationTokenProvider.ScopedToken mint(String repository) {
        RepositoryName requested = parse(repository);
        String pattern = candidatePattern(requested);
        Pageable window = PageRequest.of(0, MAX_CANDIDATES + 1);
        List<AttemptEntity> attemptCandidates = attempts.findCandidatesByRepositoryFullName(pattern, window);
        List<PracticalChallengeEntity> challengeCandidates =
                challenges.findCandidatesByRepositoryFullName(pattern, window);
        requireBounded(attemptCandidates, challengeCandidates);

        List<AuthorizedSource> sources = new ArrayList<>(authorizeAttempts(attemptCandidates, requested));
        sources.addAll(authorizeChallenges(challengeCandidates, requested));
        authorizeSnapshotRepositories(requested).ifPresent(sources::add);

        if (sources.size() > MAX_AUTHORIZED_SOURCES) {
            LOG.warn("Refused read token for repository {}: ambiguous registered resource", requested.fullName());
            throw new GitHubTokenScopeException(AMBIGUOUS_MESSAGE);
        }
        if (sources.isEmpty()) {
            LOG.warn("Refused read token for repository {}: not a registered resource", requested.fullName());
            throw new GitHubTokenScopeException(DENIED_MESSAGE);
        }
        return mint(sources.getFirst(), requested);
    }

    private List<AuthorizedSource> authorizeAttempts(List<AttemptEntity> candidates, RepositoryName requested) {
        List<AuthorizedSource> sources = new ArrayList<>();
        for (AttemptEntity attempt : candidates) {
            PathMatch match = pathMatch(attempt.getRepositoryUrl(), requested);
            if (match == PathMatch.UNRELATED) {
                continue;
            }
            if (match == PathMatch.INVALID || !isProvisioned(attempt)) {
                throw denied();
            }
            GitCourseConfig config = cohortConfig(attempt.getCourseCohortId());
            if (!matches(config, attempt.getRepositoryUrl(), requested)) {
                throw denied();
            }
            sources.add(AuthorizedSource.fromCohort(config));
        }
        return sources;
    }

    private List<AuthorizedSource> authorizeChallenges(List<PracticalChallengeEntity> candidates,
            RepositoryName requested) {
        List<PracticalChallengeEntity> matching = new ArrayList<>();
        for (PracticalChallengeEntity challenge : candidates) {
            PathMatch match = pathMatch(challenge.getRepositoryUrl(), requested);
            if (match == PathMatch.INVALID) {
                throw denied();
            }
            if (match == PathMatch.MATCH) {
                matching.add(challenge);
            }
        }
        if (matching.isEmpty()) {
            return List.of();
        }
        for (PracticalChallengeEntity challenge : matching) {
            if (!isProvisioned(challenge)) {
                throw denied();
            }
        }
        OrganizationGitRepositoryConfig organization = resolveOrganization(organizationOf(matching));
        List<AuthorizedSource> sources = new ArrayList<>();
        for (PracticalChallengeEntity challenge : matching) {
            if (!matches(organization, challenge.getRepositoryUrl(), requested)) {
                throw denied();
            }
            sources.add(AuthorizedSource.fromOrganization(organization));
        }
        return sources;
    }

    /**
     * Reads the single persisted organization of the challenges that match one
     * repository. A missing or ambiguous tenant never selects a configuration.
     * @param challenges matching challenge rows
     * @return the organization of the persisted challenges
     */
    private static UUID organizationOf(List<PracticalChallengeEntity> challenges) {
        Set<UUID> organizations = new LinkedHashSet<>();
        for (PracticalChallengeEntity challenge : challenges) {
            UUID organizationId = challenge.getOrganizationId();
            if (organizationId == null) {
                throw denied();
            }
            organizations.add(organizationId);
        }
        if (organizations.size() != SINGLE_ORGANIZATION) {
            throw new GitHubTokenScopeException(AMBIGUOUS_MESSAGE);
        }
        return organizations.iterator().next();
    }

    private Optional<AuthorizedSource> authorizeSnapshotRepositories(RepositoryName requested) {
        Set<String> cohorts = new LinkedHashSet<>();
        regrades.ifPresent(repository ->
                cohorts.addAll(repository.findCohortIdsBySnapshotRepository(requested.fullName())));
        cohorts.addAll(previewSnapshots.findCohortIdsBySnapshotRepository(requested.fullName()));
        if (cohorts.isEmpty()) {
            return Optional.empty();
        }
        CanonicalConfig agreed = null;
        GitCourseConfig agreedConfig = null;
        for (String cohort : cohorts) {
            GitCourseConfig config = cohortConfig(cohort);
            CanonicalConfig candidate = trustedConfig(config);
            if (candidate == null || !requested.owner().equalsIgnoreCase(config.organizationOrGroup())) {
                throw denied();
            }
            if (agreed == null) {
                agreed = candidate;
                agreedConfig = config;
            } else if (!agreed.equals(candidate)) {
                throw new GitHubTokenScopeException(COHORT_MESSAGE);
            }
        }
        return Optional.of(AuthorizedSource.fromCohort(agreedConfig));
    }

    private GitHubInstallationTokenProvider.ScopedToken mint(AuthorizedSource source, RepositoryName requested) {
        if (source.organization() != null) {
            return tokenProvider.readOnlyScopedInstallationToken(source.organization(), requested.owner(),
                    requested.name());
        }
        return tokenProvider.readOnlyScopedInstallationToken(source.cohort(), requested.owner(), requested.name());
    }

    private OrganizationGitRepositoryConfig resolveOrganization(UUID organizationId) {
        OrganizationGitRepositoryConfigPort port = organizationGitRepositoryConfigPort
                .orElseThrow(() -> new GitHubTokenScopeException(ORGANIZATION_MESSAGE));
        try {
            return port.resolve(organizationId);
        } catch (OrganizationGitRepositoryNotConfiguredException
                | OrganizationGitRepositoryInoperableException notOperable) {
            throw new GitHubTokenScopeException(ORGANIZATION_MESSAGE);
        } catch (OrganizationGitRepositoryUnavailableException unavailable) {
            throw new ProviderTransientException(ORGANIZATION_UNAVAILABLE_MESSAGE, unavailable);
        }
    }

    private GitCourseConfig cohortConfig(String cohortId) {
        if (cohortId == null || cohortId.isBlank()) {
            throw denied();
        }
        try {
            return courseGitConfigPort.findByCohortId(cohortId)
                    .orElseThrow(() -> new GitHubTokenScopeException(COHORT_MESSAGE));
        } catch (RuntimeException unavailable) {
            throw new GitHubTokenScopeException(COHORT_MESSAGE);
        }
    }

    private static boolean isProvisioned(AttemptEntity attempt) {
        return attempt != null
                && attempt.isWorkspaceReady()
                && isPresent(attempt.getRepositoryUrl())
                && isPresent(attempt.getCourseCohortId());
    }

    private static boolean isProvisioned(PracticalChallengeEntity challenge) {
        return challenge != null
                && challenge.isReady()
                && isPresent(challenge.getRepositoryUrl())
                && isPresent(challenge.getVersionCommitSha())
                && isPresent(challenge.getSanitizedTemplateCommitSha());
    }

    private static boolean matches(GitCourseConfig config, String storedUrl, RepositoryName requested) {
        if (config == null || config.providerType() != GitProviderType.GITHUB) {
            return false;
        }
        if (config.organizationOrGroup() == null
                || !requested.owner().equalsIgnoreCase(config.organizationOrGroup())) {
            return false;
        }
        CanonicalRepository expected = canonicalFrom(config.baseUrl(), requested);
        CanonicalRepository stored = canonicalStored(storedUrl);
        return expected != null && expected.equals(stored);
    }

    private static boolean matches(OrganizationGitRepositoryConfig config, String storedUrl, RepositoryName requested) {
        if (config == null || config.provider() != GitProviderType.GITHUB) {
            return false;
        }
        if (config.organization() == null || !requested.owner().equalsIgnoreCase(config.organization())) {
            return false;
        }
        CanonicalRepository expected = canonicalFrom(config.apiBaseUrl(), requested);
        CanonicalRepository stored = canonicalStored(storedUrl);
        return expected != null && expected.equals(stored);
    }

    private static CanonicalConfig trustedConfig(GitCourseConfig config) {
        if (config == null || config.providerType() != GitProviderType.GITHUB) {
            return null;
        }
        URI apiBase = parseUri(config.baseUrl());
        if (apiBase == null || !isHttp(apiBase) || apiBase.getHost() == null) {
            return null;
        }
        return new CanonicalConfig(lower(apiBase.getScheme()), webHost(apiBase.getHost()), effectivePort(apiBase),
                lower(config.organizationOrGroup()));
    }

    private static CanonicalRepository canonicalFrom(String baseUrl, RepositoryName requested) {
        URI parsed = parseUri(baseUrl);
        return parsed == null ? null : canonicalFrom(parsed, requested);
    }

    private static CanonicalRepository canonicalFrom(URI apiBase, RepositoryName requested) {
        if (!isHttp(apiBase) || apiBase.getHost() == null) {
            return null;
        }
        return new CanonicalRepository(lower(apiBase.getScheme()), webHost(apiBase.getHost()), effectivePort(apiBase),
                lower(requested.owner()), lower(requested.name()));
    }

    private static CanonicalRepository canonicalStored(String repositoryUrl) {
        URI parsed = parseUri(repositoryUrl);
        if (parsed == null || !isHttp(parsed) || parsed.getHost() == null
                || parsed.getUserInfo() != null || parsed.getQuery() != null || parsed.getFragment() != null) {
            return null;
        }
        String path = parsed.getPath();
        if (path == null || !path.startsWith("/") || path.endsWith("/")) {
            return null;
        }
        String[] segments = path.substring(1).split("/", -1);
        if (segments.length != 2 || !SEGMENT.matcher(segments[0]).matches()
                || !SEGMENT.matcher(segments[1]).matches()) {
            return null;
        }
        return new CanonicalRepository(lower(parsed.getScheme()), lower(parsed.getHost()), effectivePort(parsed),
                lower(segments[0]), lower(segments[1]));
    }

    private static PathMatch pathMatch(String repositoryUrl, RepositoryName requested) {
        CanonicalRepository stored = canonicalStored(repositoryUrl);
        if (stored == null) {
            return PathMatch.INVALID;
        }
        if (stored.owner().equals(lower(requested.owner())) && stored.name().equals(lower(requested.name()))) {
            return PathMatch.MATCH;
        }
        return PathMatch.UNRELATED;
    }

    private static URI parseUri(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new URI(value.trim());
        } catch (URISyntaxException malformed) {
            return null;
        }
    }

    private static boolean isHttp(URI uri) {
        String scheme = lower(uri.getScheme());
        return "https".equals(scheme) || "http".equals(scheme);
    }

    private static String webHost(String apiHost) {
        String host = lower(apiHost);
        return GITHUB_API_HOST.equals(host) ? GITHUB_WEB_HOST : host;
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equals(lower(uri.getScheme())) ? HTTPS_PORT : HTTP_PORT;
    }

    private static RepositoryName parse(String repository) {
        String value = repository == null ? "" : repository.trim();
        int separator = value.indexOf('/');
        if (separator <= 0 || separator != value.lastIndexOf('/') || separator == value.length() - 1) {
            throw new InvalidWorkspacePathException(INVALID_MESSAGE);
        }
        String owner = value.substring(0, separator);
        String name = value.substring(separator + 1);
        if (!SEGMENT.matcher(owner).matches() || !SEGMENT.matcher(name).matches()
                || owner.length() > MAX_OWNER_LENGTH || name.length() > MAX_REPOSITORY_LENGTH) {
            throw new InvalidWorkspacePathException(INVALID_MESSAGE);
        }
        return new RepositoryName(owner, name);
    }

    private static String candidatePattern(RepositoryName requested) {
        StringBuilder pattern = new StringBuilder("%/");
        appendEscaped(pattern, lower(requested.owner()));
        pattern.append('/');
        appendEscaped(pattern, lower(requested.name()));
        return pattern.toString();
    }

    private static void appendEscaped(StringBuilder pattern, String value) {
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current == LIKE_ESCAPE || current == '%' || current == '_') {
                pattern.append(LIKE_ESCAPE);
            }
            pattern.append(current);
        }
    }

    private static void requireBounded(List<AttemptEntity> attemptCandidates,
            List<PracticalChallengeEntity> challengeCandidates) {
        if (attemptCandidates.size() > MAX_CANDIDATES || challengeCandidates.size() > MAX_CANDIDATES) {
            throw new GitHubTokenScopeException(AMBIGUOUS_MESSAGE);
        }
    }

    private static GitHubTokenScopeException denied() {
        return new GitHubTokenScopeException(DENIED_MESSAGE);
    }

    private static String lower(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Requested repository full name.
     * @param owner repository owner
     * @param name repository name
     */
    private record RepositoryName(String owner, String name) {

        private String fullName() {
            return owner + "/" + name;
        }
    }

    /**
     * Canonical provider location and repository path.
     * @param scheme URL scheme
     * @param host provider host
     * @param port provider port
     * @param owner repository owner
     * @param name repository name
     */
    private record CanonicalRepository(String scheme, String host, int port, String owner, String name) {
    }

    /**
     * Canonical trusted configuration tuple used to compare regrade snapshots.
     * @param scheme URL scheme
     * @param host provider host
     * @param port provider port
     * @param organization trusted organization
     */
    private record CanonicalConfig(String scheme, String host, int port, String organization) {
    }

    /**
     * The trusted source that authorized the token.
     * @param cohort cohort configuration, null for an institutional source
     * @param organization institutional template configuration, null for a cohort source
     */
    private record AuthorizedSource(GitCourseConfig cohort, OrganizationGitRepositoryConfig organization) {

        private static AuthorizedSource fromCohort(GitCourseConfig config) {
            return new AuthorizedSource(config, null);
        }

        private static AuthorizedSource fromOrganization(OrganizationGitRepositoryConfig config) {
            return new AuthorizedSource(null, config);
        }
    }

    /** How a stored URL relates to the requested repository path. */
    private enum PathMatch {
        /** The stored URL identifies the requested repository. */
        MATCH,
        /** The stored URL identifies another repository. */
        UNRELATED,
        /** The stored URL cannot be parsed. */
        INVALID
    }
}
