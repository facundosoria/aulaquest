package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.RepositorySlug;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentRepositoryCleanupResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionDiff;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChange;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionFileChangeStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.SubmissionReviewBudget;
import ar.edu.utn.frc.tup.p4.workspace.application.AttemptSubmissionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitTreeTruncatedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderUnprocessableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * GitHub implementation of {@link GitProviderPort}. Every call resolves an
 * installation token through {@link GitHubInstallationTokenProvider} and never
 * touches a credential: the domain only receives repository references, shas
 * and files. Repositories are always generated from a template, never forked.
 */
@SuppressWarnings({"PMD.GodClass", "PMD.CommentSize", "PMD.PreserveStackTrace"})
public class GitHubProviderAdapter extends AbstractRestGitClient implements GitProviderPort, DisposableBean {

    /**
     * Adapter logger.
     */
    private static final Logger LOG = LoggerFactory.getLogger(GitHubProviderAdapter.class);

    /**
     * Name of the provisioning phase that probes for an existing repository.
     */
    private static final String PHASE_REPO_PROBE = "repo_probe";

    /** Name of the provisioning phase that mints the installation token. */
    private static final String PHASE_TOKEN = "token";

    /** Name of the provisioning phase that waits for the generated head. */
    private static final String PHASE_HEAD_WAIT = "head_wait";

    /** Prefix of the message that reports an unusable challenge template repository. */
    private static final String TEMPLATE_REPOSITORY_ERROR = "The challenge template repository ";

    /**
     * Path of a repository.
     */
    private static final String REPOSITORY_PATH = "/repos/{owner}/{repo}";

    /**
     * Path that generates a repository from a template repository.
     */
    private static final String GENERATE_PATH = "/repos/{owner}/{repo}/generate";

    /**
     * Path of a git reference under heads.
     */
    private static final String HEAD_REF_PATH = "/repos/{owner}/{repo}/git/ref/heads/{ref}";

    /**
     * Path that updates a git reference under heads.
     */
    private static final String UPDATE_REF_PATH = "/repos/{owner}/{repo}/git/refs/heads/{ref}";

    /**
     * Path that creates a git reference, used to open a new branch.
     */
    private static final String HEADS_PREFIX = "refs/heads/";

    /** GitHub ref creation endpoint. */
    private static final String CREATE_REF_PATH = "/repos/{owner}/{repo}/git/refs";

    /**
     * Path that lists the branches of a repository, newest page first.
     */
    private static final String LIST_REFS_PATH =
            "/repos/{owner}/{repo}/branches?per_page={perPage}&page={page}";

    /**
     * Path that lists every git reference of a repository, including tags, used
     * before a safe cleanup to prove there is no work beyond the provisioning snapshot.
     */
    private static final String LIST_ALL_REFS_PATH = "/repos/{owner}/{repo}/git/refs";

    /**
     * Path that deletes a branch ref.
     */
    private static final String DELETE_REF_PATH = "/repos/{owner}/{repo}/git/refs/heads/{ref}";

    /**
     * Page size of the branch listing.
     */
    private static final int REF_PAGE_SIZE = 100;

    /**
     * Maximum pages read while listing branches; a repository with more branches
     * is refused instead of silently truncated.
     */
    private static final int MAX_REF_PAGES = 50;

    /**
     * Path that creates a git blob.
     */
    private static final String BLOBS_PATH = "/repos/{owner}/{repo}/git/blobs";

    /**
     * Path of a git blob.
     */
    private static final String BLOB_PATH = "/repos/{owner}/{repo}/git/blobs/{sha}";

    /**
     * Path that creates a git tree.
     */
    private static final String CREATE_TREE_PATH = "/repos/{owner}/{repo}/git/trees";

    /**
     * Path that reads a git tree recursively.
     */
    private static final String TREE_PATH = "/repos/{owner}/{repo}/git/trees/{ref}?recursive=1";

    /**
     * Path that reads one git tree without recursion.
     */
    private static final String TREE_OBJECT_PATH = "/repos/{owner}/{repo}/git/trees/{ref}";

    /**
     * Path that creates a git commit.
     */
    private static final String CREATE_COMMIT_PATH = "/repos/{owner}/{repo}/git/commits";

    /**
     * Path of a git commit.
     */
    private static final String COMMIT_PATH = "/repos/{owner}/{repo}/git/commits/{sha}";

    /**
     * Path that lists the commits of the branch the caller asks for.
     */
    private static final String COMMITS_PATH = "/repos/{owner}/{repo}/commits?sha={ref}&per_page={limit}";

    /** Path that creates a repository in the organization. */
    private static final String ORGANIZATION_REPOSITORIES_PATH = "/orgs/{org}/repos";

    /** Path that creates the first file of a repository through the Contents API. */
    private static final String CONTENTS_PATH = "/repos/{owner}/{repo}/contents/{path}";

    /**
     * Reserved path of the first commit written to an empty destination. It is
     * never part of the certified snapshot, which replaces its whole tree.
     */
    private static final String BOOTSTRAP_PATH = ".practical-workspace-bootstrap";

    /** Message of the first commit that initializes an empty destination. */
    private static final String BOOTSTRAP_MESSAGE = "Initialize the repository for the workspace snapshot";

    /** Content of the first commit, kept out of the final snapshot tree. */
    private static final String BOOTSTRAP_CONTENT = "practical-challenge-service workspace bootstrap\n";

    /** Exact git blob sha of {@link #BOOTSTRAP_CONTENT}, so foreign bytes are never adopted. */
    private static final String BOOTSTRAP_BLOB_SHA = gitBlobSha(BOOTSTRAP_CONTENT);

    /** Seconds to wait when the Contents API answers a rate limit. */
    private static final long RATE_LIMIT_RETRY_SECONDS = 60L;

    /** File that the platform repository gets from its auto-initialization, removed from snapshots. */
    private static final String AUTO_INIT_README = "README.md";

    /**
     * File mode of a regular file in a git tree.
     */
    private static final String FILE_MODE = "100644";

    /** Exact ownership-marker prefix of an attempt repository. */
    private static final String ATTEMPT_MARKER_PREFIX = "practical-attempt:";

    /** Exact ownership-marker prefix of a challenge template repository. */
    private static final String TEMPLATE_MARKER_PREFIX = "practical-template:";

    /** Regular-file mode accepted from a certified template tree. */
    private static final String REGULAR_FILE_MODE = "100644";

    /** Executable-file mode accepted from a certified template tree. */
    private static final String EXECUTABLE_FILE_MODE = "100755";

    /** Symbolic-link mode accepted from a certified template tree. */
    private static final String SYMLINK_MODE = "120000";

    /** Git object type of a directory entry. */
    private static final String TREE_TYPE = "tree";

    /** Git object type of a submodule entry, which is refused. */
    private static final String GIT_COMMIT_TYPE = "commit";

    /** Git LFS pointer prefix, refused because the snapshot is not the real bytes. */
    private static final String LFS_POINTER_PREFIX = "version https://git-lfs.github.com/spec/v1";

    /** Maximum tree depth walked from a certified template commit. */
    private static final int MAX_TREE_DEPTH = 100;

    /**
     * Git object type of a blob.
     */
    private static final String BLOB_TYPE = "blob";

    /**
     * Base64 encoding marker of the blob and content payloads.
     */
    private static final String BASE64_ENCODING = "base64";

    /** Blob encoding the provider uses when it returns the text verbatim. */
    private static final String UTF8_ENCODING = "utf-8";

    /**
     * Folder that is never served to the editor.
     */
    private static final String TESTS_FOLDER = "tests";

    /**
     * Default branch used when the provider does not report one.
     */
    private static final String DEFAULT_BRANCH = "main";

    /** Private tests branch a composite base template ships. */
    private static final String TESTS_BRANCH = "tests";

    /**
     * Editor root used when the configuration does not set one.
     */
    private static final String DEFAULT_EDITOR_ROOT = "";

    /**
     * Name used as the committer of every commit, so the app signs the history.
     */
    private static final String APP_COMMITTER_NAME = "practical-challenge-service";

    /**
     * Email used as the committer of every commit.
     */
    private static final String APP_COMMITTER_EMAIL = "practical-challenge-service@students.local";

    /**
     * Smallest page size accepted by the commits endpoint.
     */
    private static final int MIN_PAGE_SIZE = 1;

    /**
     * Largest page size accepted by the commits endpoint.
     */
    private static final int MAX_PAGE_SIZE = 100;

    /**
     * Flow reported by the timings of the challenge template creation.
     */
    private static final String FLOW_CHALLENGE = ProvisioningTimings.FLOW_CHALLENGE_CREATE;

    /**
     * Flow reported by the timings of the attempt repository provisioning.
     */
    private static final String FLOW_ATTEMPT = ProvisioningTimings.FLOW_ATTEMPT_START;

    /**
     * Approximate characters a tree entry weighs in the listing cache.
     */
    private static final long TREE_ENTRY_WEIGHT = 120L;

    /** Core threads of the auxiliary pool; they time out when idle. */
    private static final int AUXILIARY_CORE_THREADS = 1;

    /** Maximum threads of the auxiliary pool. */
    private static final int AUXILIARY_MAX_THREADS = 4;

    /** Queue slots of the auxiliary pool before the caller runs the task itself. */
    private static final int AUXILIARY_QUEUE_CAPACITY = 8;

    /** Seconds an idle auxiliary thread lives. */
    private static final long AUXILIARY_KEEP_ALIVE_SECONDS = 30L;

    /**
     * Response type of a repository.
     */
    private static final ParameterizedTypeReference<GitHubRepository> REPOSITORY_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of a git reference.
     */
    private static final ParameterizedTypeReference<List<GitHubReference>> ALL_REFS_TYPE =
            new ParameterizedTypeReference<>() { };

    /**
     * Response type of a git reference.
     */
    private static final ParameterizedTypeReference<GitHubReference> REFERENCE_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of a branch listing.
     */
    private static final ParameterizedTypeReference<List<GitHubBranch>> BRANCH_LIST_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of a git commit.
     */
    private static final ParameterizedTypeReference<GitHubCommit> COMMIT_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of a git blob.
     */
    private static final ParameterizedTypeReference<GitHubBlob> BLOB_TYPE_REFERENCE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of a git tree.
     */
    private static final ParameterizedTypeReference<GitHubTree> TREE_TYPE_REFERENCE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of a recursive tree listing.
     */
    private static final ParameterizedTypeReference<TreeListing> TREE_LISTING_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of a blob content.
     */
    private static final ParameterizedTypeReference<BlobContent> BLOB_CONTENT_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of a file written through the Contents API.
     */
    private static final ParameterizedTypeReference<ContentsWriteResponse> CONTENTS_WRITE_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of the commit history listing.
     */
    private static final ParameterizedTypeReference<List<HistoryCommit>> HISTORY_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Response type of the compare endpoint used by the submission diff.
     */
    private static final ParameterizedTypeReference<GitHubCompare> COMPARE_TYPE =
            new ParameterizedTypeReference<>() {
            };

    /**
     * Path that compares the verified starting commit with the submission.
     */
    private static final String COMPARE_PATH = "/repos/{owner}/{repo}/compare/{base}...{head}";

    /**
     * Maximum number of files GitHub lists in one compare response. A response
     * with this many files may have been cut, so the diff is reported as truncated.
     */
    private static final int MAX_COMPARE_FILES = 300;

    /**
     * Module properties that carry the editor root.
     */
    private final WorkspaceGitProperties properties;

    /**
     * Provider of the installation token used by every call.
     */
    private final GitHubInstallationTokenProvider tokenProvider;

    /** Exact Smart HTTP receive-pack ref updater. */
    private final SmartHttpRefCasClient refCasClient;

    /** Smart HTTP base URL of the provider host. */
    private final String gitBaseUrl;

    /**
     * Time source and sleeper of the readiness polling.
     */
    private final PollingClock clock;

    /**
     * Timing of the phases of the provisioning flows.
     */
    private final ProvisioningTimings timings;

    /**
     * Runs the template marking next to the head wait. It is bounded: when every
     * thread and queue slot is busy the marking runs on the calling thread
     * (sequential, exactly as with the parallel marking off) instead of piling up
     * threads.
     */
    private final ExecutorService auxiliaryPool = boundedAuxiliaryPool();

    /**
     * Bounded pool that reads the blobs of a tree concurrently, or null when
     * they are read sequentially on the calling thread.
     */
    private final ExecutorService blobPool;

    /**
     * Contents of blobs, addressed by repository and blob sha.
     */
    private final ImmutableObjectCache<String> blobCache;

    /**
     * Raw bytes of blobs read for validation, addressed by repository and blob sha.
     */
    private final ImmutableObjectCache<byte[]> blobBytesCache;

    /**
     * Tree sha of a commit, addressed by repository and commit sha.
     */
    private final ImmutableObjectCache<String> commitTreeCache;

    /**
     * Recursive listings of a frozen commit, addressed by repository and
     * commit sha. A listing addressed by a branch is never cached.
     */
    private final ImmutableObjectCache<TreeListing> treeListingCache;

    /**
     * Creates the adapter on top of the configured REST client builder.
     * @param clientBuilder the builder provided by the application context
     * @param gitProperties the module properties
     * @param installationTokenProvider the shared installation token provider
     */
    public GitHubProviderAdapter(RestClient.Builder clientBuilder, WorkspaceGitProperties gitProperties,
            GitHubInstallationTokenProvider installationTokenProvider) {
        this(clientBuilder, gitProperties, installationTokenProvider, ProvisioningTimings.logOnly());
    }

    /**
     * Creates the adapter reporting its timings to the given collaborator.
     * @param clientBuilder the builder provided by the application context
     * @param gitProperties the module properties
     * @param installationTokenProvider the shared installation token provider
     * @param provisioningTimings the timings of the provider calls and phases
     */
    public GitHubProviderAdapter(RestClient.Builder clientBuilder, WorkspaceGitProperties gitProperties,
            GitHubInstallationTokenProvider installationTokenProvider, ProvisioningTimings provisioningTimings) {
        this(clientBuilder, gitProperties, installationTokenProvider, provisioningTimings, PollingClock.SYSTEM);
    }

    GitHubProviderAdapter(RestClient.Builder clientBuilder, WorkspaceGitProperties gitProperties,
            GitHubInstallationTokenProvider installationTokenProvider, PollingClock pollingClock) {
        this(clientBuilder, gitProperties, installationTokenProvider, ProvisioningTimings.logOnly(), pollingClock);
    }

    @SuppressWarnings("PMD.NullAssignment")
    GitHubProviderAdapter(RestClient.Builder clientBuilder, WorkspaceGitProperties gitProperties,
            GitHubInstallationTokenProvider installationTokenProvider, ProvisioningTimings provisioningTimings,
            PollingClock pollingClock) {
        super(clientBuilder, gitProperties, gitProperties.getGithub().getBaseUrl());
        useTimings(provisioningTimings);
        this.timings = provisioningTimings;
        this.properties = gitProperties;
        this.tokenProvider = installationTokenProvider;
        this.refCasClient = new SmartHttpRefCasClient(
                java.time.Duration.ofMillis(gitProperties.getRequestTimeoutMs()));
        this.gitBaseUrl = gitProperties.getGithub().getGitBaseUrl();
        this.clock = pollingClock;
        int concurrency = gitProperties.getBlobFetchConcurrency();
        this.blobPool = concurrency > 1
                ? Executors.newFixedThreadPool(concurrency, new NamedDaemonThreads("git-blob-reader-")) : null;
        int maxEntries = gitProperties.getImmutableCacheMaxEntries();
        long maxChars = gitProperties.getImmutableCacheMaxChars();
        this.blobCache = new ImmutableObjectCache<>(maxEntries, maxChars, String::length);
        this.blobBytesCache = new ImmutableObjectCache<>(maxEntries, maxChars, bytes -> bytes.length);
        this.commitTreeCache = new ImmutableObjectCache<>(maxEntries, maxChars, String::length);
        this.treeListingCache = new ImmutableObjectCache<>(maxEntries, maxChars,
                listing -> listing.tree() == null ? 1L : listing.tree().size() * TREE_ENTRY_WEIGHT);
    }

    private static ExecutorService boundedAuxiliaryPool() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(AUXILIARY_CORE_THREADS, AUXILIARY_MAX_THREADS,
                AUXILIARY_KEEP_ALIVE_SECONDS, TimeUnit.SECONDS, new LinkedBlockingQueue<>(AUXILIARY_QUEUE_CAPACITY),
                new NamedDaemonThreads("git-aux-"), new ThreadPoolExecutor.CallerRunsPolicy());
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    /**
     * Releases the resources held by the adapter when the context closes.
     */
    @Override
    public void destroy() {
        auxiliaryPool.shutdownNow();
        if (blobPool != null) {
            blobPool.shutdownNow();
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public GitProviderType getProviderType() {
        return GitProviderType.GITHUB;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig courseConfig,
            CreateWorkspaceCommand command) {
        String organization = organization(courseConfig);
        String repositoryName = command.repositoryName();
        String subject = organization + "/" + repositoryName;
        String token = phase(FLOW_ATTEMPT, PHASE_TOKEN, subject, () -> tokenProvider.installationToken(courseConfig));
        Optional<GitHubRepository> existing = phase(FLOW_ATTEMPT, PHASE_REPO_PROBE, subject,
                () -> getOptional(REPOSITORY_PATH, token, REPOSITORY_TYPE, organization, repositoryName));
        GitHubRepository repository;
        if (existing.isPresent()) {
            repository = existing.get();
        } else {
            try {
                repository = generateStudentRepository(token, organization, repositoryName,
                        command.templateRepository());
            } catch (ProviderUnprocessableException refused) {
                // A retry must not fail because a previous, interrupted or
                // overlapping run already created the repository: generate answers
                // 422 "name already exists on this account" when it races the
                // create-or-reuse probe. Re-probe; the repository that exists now
                // is the one that run created, so it is reused and the run
                // proceeds to verify it. A genuine rejection (the name is still
                // free) keeps propagating.
                repository = phase(FLOW_ATTEMPT, PHASE_REPO_PROBE, subject,
                        () -> getOptional(REPOSITORY_PATH, token, REPOSITORY_TYPE, organization, repositoryName))
                        .orElseThrow(() -> refused);
            }
        }
        return toWorkspaceRepository(FLOW_ATTEMPT, repository, organization, repositoryName, token);
    }

    /**
     * {@inheritDoc}
     * Reads the certified immutable template tree with the global read-only
     * single-repository token, then creates and initializes the destination
     * with the cohort authorization. The source and destination credentials,
     * hosts and organizations remain separate. An existing destination is
     * reused only when its exact ownership marker, owner, name, privacy and
     * branch match and its tree is empty or already the expected snapshot.
     */
    @Override
    public WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, String templateCommitSha,
            CreateWorkspaceCommand command) {
        requireResolvedDestination(destinationConfig);
        requireResolvedGlobalSource(templateSourceConfig);
        requireImmutableTemplateCommit(templateCommitSha);
        String marker = requireOwnershipMarker(command.ownershipMarker(), ATTEMPT_MARKER_PREFIX);
        URI destinationBaseUrl = baseUri(destinationConfig);
        URI sourceBaseUrl = baseUri(templateSourceConfig);
        String organization = organization(destinationConfig);
        String repositoryName = command.repositoryName();
        String subject = organization + "/" + repositoryName;
        RepositorySlug template = RepositorySlug.of(command.templateRepository());
        String sourceToken = phase(FLOW_ATTEMPT, PHASE_TOKEN, subject,
                () -> tokenProvider.readOnlyScopedInstallationToken(templateSourceConfig, template.owner(),
                        template.name()).token());
        assertTemplateReady(sourceBaseUrl, sourceToken, template);
        String sourceTreeSha = phase(FLOW_ATTEMPT, "source_tree", subject,
                () -> commitTreeSha(sourceBaseUrl, sourceToken, template, templateCommitSha));
        List<SourceBlob> sourceTree = phase(FLOW_ATTEMPT, "source_snapshot", subject,
                () -> completeSourceTree(sourceBaseUrl, sourceToken, template, sourceTreeSha));
        String destinationToken = phase(FLOW_ATTEMPT, PHASE_TOKEN, subject,
                () -> tokenProvider.installationToken(destinationConfig));
        Optional<GitHubRepository> existing = phase(FLOW_ATTEMPT, PHASE_REPO_PROBE, subject,
                () -> findRepository(destinationBaseUrl, destinationToken, organization, repositoryName));
        if (existing.isPresent()) {
            return reuseOrCompleteDestination(destinationConfig, command, templateCommitSha, sourceTree,
                    sourceTreeSha, existing.get(), marker);
        }
        GitHubRepository created;
        try {
            created = phase(FLOW_ATTEMPT, "create_destination", subject, () -> post(destinationBaseUrl,
                    ORGANIZATION_REPOSITORIES_PATH, destinationToken,
                    new CreateOrganizationRepositoryRequest(repositoryName, true, false, marker),
                    REPOSITORY_TYPE, organization));
        } catch (ProviderUnprocessableException refused) {
            Optional<GitHubRepository> raced = phase(FLOW_ATTEMPT, PHASE_REPO_PROBE, subject,
                    () -> findRepository(destinationBaseUrl, destinationToken, organization, repositoryName));
            if (raced.isEmpty()) {
                throw refused;
            }
            return reuseOrCompleteDestination(destinationConfig, command, templateCommitSha, sourceTree,
                    sourceTreeSha, raced.get(), marker);
        }
        return completeDestination(destinationConfig, command, templateCommitSha, sourceTree, sourceTreeSha,
                created, marker);
    }

    private WorkspaceRepository reuseOrCompleteDestination(GitCourseConfig destinationConfig,
            CreateWorkspaceCommand command, String templateCommitSha, List<SourceBlob> sourceTree,
            String sourceTreeSha, GitHubRepository existing, String marker) {
        String organization = organization(destinationConfig);
        String repositoryName = command.repositoryName();
        requireOwnedRepository(existing, organization, repositoryName, command.branch(), marker);
        URI destinationBaseUrl = baseUri(destinationConfig);
        String readToken = tokenProvider.readOnlyScopedInstallationToken(destinationConfig, organization,
                repositoryName).token();
        // A retry starts right after the writes of the failed attempt, so a lagging replica can still hide the branch
        // (409/404) or show its previous head. Wait for a head to settle before deciding what the repository holds.
        Optional<String> head = settledDestinationHead(destinationBaseUrl, readToken, organization, repositoryName,
                command.branch());
        if (head.isEmpty()) {
            return completeDestination(destinationConfig, command, templateCommitSha, sourceTree, sourceTreeSha,
                    existing, marker);
        }
        String destinationTreeSha = commitTreeSha(destinationBaseUrl, readToken,
                RepositorySlug.of(organization + "/" + repositoryName), head.get());
        if (sourceTreeSha.equals(destinationTreeSha)) {
            return new WorkspaceRepository(repositoryId(existing, organization, repositoryName),
                    existing.htmlUrl(), command.branch(), head.get());
        }
        if (!isBootstrapCommit(destinationBaseUrl, readToken,
                RepositorySlug.of(organization + "/" + repositoryName), head.get())) {
            throw new ChallengeTemplateNotReadyException(
                    "The existing destination repository does not match the certified template snapshot");
        }
        // The bootstrap head may be stale: the failed attempt can already have moved the branch to the snapshot.
        // One cheap re-read after the initial delay avoids uploading the whole tree again in that case.
        sleep(properties.getGenerateReadyInitialDelayMs());
        Optional<String> reread = tryHead(destinationBaseUrl, readToken, organization, repositoryName,
                command.branch());
        if (reread.isPresent() && !reread.get().equals(head.get()) && sourceTreeSha.equals(commitTreeSha(
                destinationBaseUrl, readToken, RepositorySlug.of(organization + "/" + repositoryName),
                reread.get()))) {
            return new WorkspaceRepository(repositoryId(existing, organization, repositoryName),
                    existing.htmlUrl(), command.branch(), reread.get());
        }
        return completeDestination(destinationConfig, command, templateCommitSha, sourceTree, sourceTreeSha,
                existing, marker);
    }

    private WorkspaceRepository completeDestination(GitCourseConfig destinationConfig, CreateWorkspaceCommand command,
            String templateCommitSha, List<SourceBlob> sourceTree, String sourceTreeSha,
            GitHubRepository repository, String marker) {
        String organization = organization(destinationConfig);
        String repositoryName = command.repositoryName();
        String branch = command.branch();
        requireOwnedRepository(repository, organization, repositoryName, branch, marker);
        URI destinationBaseUrl = baseUri(destinationConfig);
        String writeToken = tokenProvider.scopedInstallationToken(destinationConfig, organization, repositoryName);
        String defaultBranch = defaultBranchOf(repository);
        String bootstrapParent = bootstrapOnlyHead(destinationBaseUrl, writeToken, organization, repositoryName,
                defaultBranch);
        String branchToUpdate = bootstrapParent != null && defaultBranch.equals(branch) ? defaultBranch : null;
        SnapshotCopy snapshotCopy = new SnapshotCopy(destinationConfig, command, templateCommitSha, sourceTree,
                sourceTreeSha, repository);
        try {
            return writeDestinationSnapshot(snapshotCopy, writeToken, bootstrapParent, branchToUpdate);
        } catch (RepositoryConflictException emptyDestination) {
            if (bootstrapParent != null || hasAnyDestinationHead(destinationBaseUrl, writeToken, organization,
                    repositoryName, defaultBranch, branch)) {
                // The provider can still answer 409 "Git Repository is empty" for a short while after the
                // repository or its first commit exists. Wait for it within the readiness budget instead of
                // failing the whole provisioning attempt; a conflict that outlasts the budget is rethrown.
                return writeSnapshotAwaitingProvider(snapshotCopy, writeToken, bootstrapParent, branchToUpdate,
                        emptyDestination);
            }
            // GitHub rejects every Git Database write with 409 "Git Repository is
            // empty" until the repository has a first commit. The Contents API
            // creates it, and the snapshot is then built on top of that commit.
            String bootstrapCommit = bootstrapEmptyDestination(destinationBaseUrl, writeToken, organization,
                    repositoryName, defaultBranch);
            String updateBranch = defaultBranch.equals(branch) ? defaultBranch : null;
            try {
                return writeDestinationSnapshot(snapshotCopy, writeToken, bootstrapCommit, updateBranch);
            } catch (RepositoryConflictException notReadyYet) {
                return writeSnapshotAwaitingProvider(snapshotCopy, writeToken, bootstrapCommit, updateBranch,
                        notReadyYet);
            }
        }
    }

    // Repeats the snapshot write while the provider keeps answering a conflict because the repository content is
    // not visible yet. The wait is bounded by the same readiness budget as the head lookup after a generate, and
    // the last conflict is rethrown when the budget is spent, so the caller still fails explicitly.
    private WorkspaceRepository writeSnapshotAwaitingProvider(SnapshotCopy copy, String writeToken,
            String parentCommitSha, String branchToUpdate, RepositoryConflictException firstConflict) {
        RepositoryConflictException[] lastConflict = {firstConflict};
        // The first probe stands for the conflict already observed: the wait pauses before the first retry.
        boolean[] observedFirst = {false};
        return pollUntil(() -> {
            if (!observedFirst[0]) {
                observedFirst[0] = true;
                return Optional.empty();
            }
            try {
                return Optional.of(writeDestinationSnapshot(copy, writeToken, parentCommitSha, branchToUpdate));
            } catch (RepositoryConflictException stillNotReady) {
                lastConflict[0] = stillNotReady;
                return Optional.empty();
            }
        }, PollObserver.NONE, "snapshot write of " + copy.command().repositoryName(), () -> lastConflict[0]);
    }

    private String bootstrapOnlyHead(URI baseUrl, String token, String organization, String repositoryName,
            String defaultBranch) {
        Optional<String> head = tryHead(baseUrl, token, organization, repositoryName, defaultBranch);
        if (head.isEmpty() || !isBootstrapCommit(baseUrl, token,
                RepositorySlug.of(organization + "/" + repositoryName), head.get())) {
            return null;
        }
        return head.get();
    }

    private boolean hasAnyDestinationHead(URI baseUrl, String token, String organization, String repositoryName,
            String defaultBranch, String branch) {
        return tryHead(baseUrl, token, organization, repositoryName, defaultBranch).isPresent()
                || !defaultBranch.equals(branch)
                && tryHead(baseUrl, token, organization, repositoryName, branch).isPresent();
    }

    private WorkspaceRepository writeDestinationSnapshot(SnapshotCopy copy, String writeToken,
            String parentCommitSha, String branchToUpdate) {
        GitCourseConfig destinationConfig = copy.destinationConfig();
        CreateWorkspaceCommand command = copy.command();
        String organization = organization(destinationConfig);
        String repositoryName = command.repositoryName();
        String branch = command.branch();
        URI destinationBaseUrl = baseUri(destinationConfig);
        List<CreateTreeEntry> entries = new ArrayList<>();
        for (SourceBlob blob : copy.sourceTree()) {
            entries.add(copySourceBlob(destinationBaseUrl, writeToken, organization, repositoryName, blob));
        }
        String destinationTreeSha = post(destinationBaseUrl, CREATE_TREE_PATH, writeToken,
                new CreateTreeRequest(null, entries), TREE_TYPE_REFERENCE, organization, repositoryName).sha();
        if (!copy.sourceTreeSha().equals(destinationTreeSha)) {
            throw new ChallengeTemplateNotReadyException(
                    "The destination tree does not match the certified template tree");
        }
        List<String> parents = parentCommitSha == null ? List.of() : List.of(parentCommitSha);
        String commitSha = post(destinationBaseUrl, CREATE_COMMIT_PATH, writeToken,
                new CreateCommitRequest("Initialize workspace from template " + copy.templateCommitSha(),
                        destinationTreeSha, parents, new CommitAuthor(APP_COMMITTER_NAME, APP_COMMITTER_EMAIL),
                        new CommitAuthor(APP_COMMITTER_NAME, APP_COMMITTER_EMAIL)),
                COMMIT_TYPE, organization, repositoryName).sha();
        try {
            writeDestinationBranch(destinationBaseUrl, writeToken, organization, repositoryName, branch,
                    branchToUpdate, commitSha);
        } catch (RepositoryConflictException | ProviderUnprocessableException race) {
            // GitHub answers 422, not 409, when the branch appeared between the probe and the
            // create. Accept the race only when the owned destination already holds the certified
            // tree: a retry may have produced a different commit for the same tree. A divergent or
            // still-missing branch keeps failing closed and is never rewritten.
            // The reads right after the write can lag: the branch can still read as nothing or as the parent this
            // commit was built on. Wait for a different head; if none shows up in time the failure is transient.
            String observed = pollUntil(() -> {
                Optional<String> head = tryHead(destinationBaseUrl, writeToken, organization, repositoryName,
                        branch);
                return head.filter(sha -> !sha.equals(parentCommitSha));
            }, PollObserver.NONE, "branch " + branch + " of " + repositoryName,
                    () -> new ProviderTransientException("The destination branch " + branch
                            + " did not settle after the update was rejected", race));
            if (!copy.sourceTreeSha().equals(commitTreeSha(destinationBaseUrl, writeToken,
                    RepositorySlug.of(organization + "/" + repositoryName), observed))) {
                throw race;
            }
            return new WorkspaceRepository(repositoryId(copy.repository(), organization, repositoryName),
                    copy.repository().htmlUrl(), branch, observed);
        }
        String readToken = tokenProvider.readOnlyScopedInstallationToken(destinationConfig, organization,
                repositoryName).token();
        String verifiedHead = awaitCopiedCommitHead(destinationBaseUrl, readToken, organization, repositoryName,
                branch, commitSha, parentCommitSha);
        String verifiedTree = commitTreeSha(destinationBaseUrl, readToken,
                RepositorySlug.of(organization + "/" + repositoryName), verifiedHead);
        if (!copy.sourceTreeSha().equals(verifiedTree)) {
            throw new ChallengeTemplateNotReadyException(
                    "The destination branch tree does not match the certified template tree");
        }
        return new WorkspaceRepository(repositoryId(copy.repository(), organization, repositoryName),
                copy.repository().htmlUrl(), branch, verifiedHead);
    }

    // GitHub serves reference reads from replicas that can lag behind the write that just moved the branch: right
    // after the update the branch can still read as the parent commit it was built on, or the new repository can
    // still answer 409 "Git Repository is empty". Only those two observations mean "not visible yet" and are
    // re-read within the readiness budget. Any other head is returned as is, so the caller compares its tree with
    // the certified one and fails fast when it is a foreign commit. A branch that does not converge in time is a
    // transient provider failure, so the provisioning is retried instead of failing the attempt terminally.
    private String awaitCopiedCommitHead(URI baseUrl, String token, String organization, String repositoryName,
            String branch, String commitSha, String parentCommitSha) {
        String subject = organization + "/" + repositoryName;
        return pollUntil(() -> tryHead(baseUrl, token, organization, repositoryName, branch)
                        .filter(sha -> !sha.equals(parentCommitSha) || sha.equals(commitSha)),
                (polls, waited, converged) -> timings.headWait(FLOW_ATTEMPT, subject, polls, waited, converged),
                "branch " + branch + " of " + repositoryName + " to point at the copied commit",
                () -> new ProviderTransientException("The destination branch does not point at the copied commit yet"));
    }

    // Waits for the branch to read as something. An exhausted wait is not an error here: the repository may be
    // genuinely empty (the failed attempt never wrote to it), which the caller handles.
    private Optional<String> settledDestinationHead(URI baseUrl, String token, String organization,
            String repositoryName, String branch) {
        try {
            return Optional.of(pollUntil(() -> tryHead(baseUrl, token, organization, repositoryName, branch),
                    PollObserver.NONE, "branch " + branch + " of " + repositoryName,
                    () -> new ProviderTransientException("The destination branch is empty")));
        } catch (ProviderTransientException stillEmpty) {
            return Optional.empty();
        }
    }

    /** Reports the outcome of a bounded wait: polls made, milliseconds waited and whether it converged. */
    @FunctionalInterface
    private interface PollObserver {
        /** Observer that ignores the outcome of the wait. */
        PollObserver NONE = (polls, waitedMs, converged) -> { };

        /**
         * Reports how a readiness wait ended.
         * @param polls probes made
         * @param waitedMs time waited, in milliseconds
         * @param converged whether the awaited value appeared
         */
        void finished(int polls, long waitedMs, boolean converged);
    }

    // Single bounded exponential-backoff wait shared by every readiness poll: probes until it returns a value,
    // pauses with the configured backoff between probes and throws onExhausted when the budget is spent.
    private <T> T pollUntil(Supplier<Optional<T>> probe, PollObserver observer, String waitingFor,
            Supplier<RuntimeException> onExhausted) {
        long startedAt = clock.nowMillis();
        long delay = properties.getGenerateReadyInitialDelayMs();
        int polls = 0;
        while (true) {
            polls++;
            Optional<T> result = probe.get();
            long waited = clock.nowMillis() - startedAt;
            if (result.isPresent()) {
                observer.finished(polls, waited, true);
                return result.get();
            }
            long pause = nextPause(polls, waited, delay);
            if (pause <= 0) {
                observer.finished(polls, waited, false);
                throw onExhausted.get();
            }
            LOG.debug("Waiting for {}, retrying in {} ms (poll {})", waitingFor, pause, polls);
            sleep(pause);
            delay = Math.min(properties.getGenerateReadyMaxDelayMs(),
                    Math.round(delay * properties.getGenerateReadyBackoffFactor()));
        }
    }

    private void writeDestinationBranch(URI baseUrl, String token, String organization, String repositoryName,
            String branch, String branchToUpdate, String commitSha) {
        if (branch.equals(branchToUpdate)) {
            Optional<GitHubReference> updated = patch(baseUrl, UPDATE_REF_PATH, token,
                    new UpdateRefRequest(commitSha, false), REFERENCE_TYPE, organization, repositoryName, branch);
            if (updated.isEmpty()) {
                throw new RepositoryConflictException(
                        "The destination branch disappeared while it was being initialized");
            }
            return;
        }
        post(baseUrl, CREATE_REF_PATH, token, new CreateRefRequest(HEADS_PREFIX + branch, commitSha),
                REFERENCE_TYPE, organization, repositoryName);
    }

    private String bootstrapEmptyDestination(URI baseUrl, String token, String organization, String repositoryName,
            String defaultBranch) {
        try {
            RestClient.RequestBodySpec request = rawRestClient(baseUrl).put()
                    .uri(CONTENTS_PATH, organization, repositoryName, BOOTSTRAP_PATH);
            ContentsWriteResponse response = authorized(request.body(
                    new CreateFileRequest(BOOTSTRAP_MESSAGE, encode(BOOTSTRAP_CONTENT), defaultBranch)), token)
                    .retrieve().body(CONTENTS_WRITE_TYPE);
            if (response == null || response.commit() == null || !isPresent(response.commit().sha())) {
                throw new ProviderClientException(
                        "The Git provider did not return the bootstrap commit of the repository");
            }
            return response.commit().sha();
        } catch (RestClientResponseException rejected) {
            throw translateBootstrapFailure(rejected);
        } catch (ResourceAccessException unreachable) {
            throw new ProviderTransientException(
                    "The Git provider did not answer the repository initialization", unreachable);
        }
    }

    private static WorkspaceException translateBootstrapFailure(RestClientResponseException rejected) {
        HttpStatusCode status = rejected.getStatusCode();
        String detail = "The Git provider rejected the repository initialization with status " + status.value();
        if (status.value() == HttpStatus.UNAUTHORIZED.value() || status.value() == HttpStatus.FORBIDDEN.value()) {
            return new ProviderAuthException(detail + ": the credential lacks the required write permission");
        }
        if (status.value() == HttpStatus.NOT_FOUND.value()) {
            return new ProviderNotFoundException(detail + ": the resource does not exist");
        }
        if (status.value() == HttpStatus.CONFLICT.value()) {
            return new RepositoryConflictException(detail + ": the request conflicts with the current state");
        }
        if (status.value() == HttpStatus.UNPROCESSABLE_CONTENT.value()) {
            return new ProviderUnprocessableException(detail);
        }
        if (status.value() == HttpStatus.TOO_MANY_REQUESTS.value()) {
            return new ProviderRateLimitException(detail, RATE_LIMIT_RETRY_SECONDS);
        }
        if (status.is5xxServerError()) {
            return new ProviderTransientException(detail);
        }
        return new ProviderClientException(detail);
    }

    private boolean isBootstrapCommit(URI baseUrl, String token, RepositorySlug slug, String commitSha) {
        try {
            TreeListing listing = get(baseUrl, TREE_PATH, token, TREE_LISTING_TYPE, slug.owner(), slug.name(),
                    commitSha);
            List<TreeEntry> entries = listing == null ? null : listing.tree();
            if (entries == null || Boolean.TRUE.equals(listing.truncated()) || entries.size() != 1) {
                return false;
            }
            TreeEntry entry = entries.getFirst();
            return BOOTSTRAP_PATH.equals(entry.path()) && BLOB_TYPE.equals(entry.type())
                    && FILE_MODE.equals(entry.mode()) && BOOTSTRAP_BLOB_SHA.equals(entry.sha());
        } catch (ProviderNotFoundException | RepositoryConflictException unreadable) {
            return false;
        }
    }

    private static String gitBlobSha(String content) {
        try {
            byte[] body = content.getBytes(StandardCharsets.UTF_8);
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            digest.update(("blob " + body.length + "\0").getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest.digest(body));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-1 is required by the Git object model", unavailable);
        }
    }

    private CreateTreeEntry copySourceBlob(URI baseUrl, String token, String organization, String repositoryName,
            SourceBlob blob) {
        String blobSha = post(baseUrl, BLOBS_PATH, token,
                new CreateBlobRequest(blob.contentBase64(), BASE64_ENCODING), BLOB_TYPE_REFERENCE,
                organization, repositoryName).sha();
        return new CreateTreeEntry(blob.path(), blob.mode(), BLOB_TYPE, blobSha);
    }

    private List<SourceBlob> completeSourceTree(URI baseUrl, String token, RepositorySlug slug, String rootTreeSha) {
        Map<String, SourceBlob> blobs = new LinkedHashMap<>();
        walkSourceTree(new SourceTreeWalk(baseUrl, token, slug, blobs, new HashSet<>()), rootTreeSha, "", 0);
        return new ArrayList<>(blobs.values());
    }

    private void walkSourceTree(SourceTreeWalk walk, String treeSha, String prefix, int depth) {
        if (depth > MAX_TREE_DEPTH) {
            throw new ChallengeTemplateNotReadyException("The template tree is deeper than the supported limit");
        }
        String key = prefix + "|" + treeSha;
        if (!walk.visited().add(key)) {
            throw new ChallengeTemplateNotReadyException("The template tree contains a repeated subtree");
        }
        TreeListing listing = get(walk.baseUrl(), TREE_OBJECT_PATH, walk.token(), TREE_LISTING_TYPE,
                walk.slug().owner(), walk.slug().name(), treeSha);
        if (listing == null || listing.tree() == null) {
            throw new ChallengeTemplateNotReadyException("The template tree is unreadable");
        }
        if (Boolean.TRUE.equals(listing.truncated())) {
            throw new ChallengeTemplateNotReadyException(
                    "The template tree listing is truncated and cannot be copied completely");
        }
        for (TreeEntry entry : listing.tree()) {
            walkSourceEntry(walk, entry, prefix, depth);
        }
    }

    private void walkSourceEntry(SourceTreeWalk walk, TreeEntry entry, String prefix, int depth) {
        if (entry == null || !isPresent(entry.path()) || !isPresent(entry.sha())) {
            throw new ChallengeTemplateNotReadyException("The template tree contains an incomplete entry");
        }
        String path = prefix.isEmpty() ? entry.path() : prefix + "/" + entry.path();
        requireSafePath(path);
        if (TREE_TYPE.equals(entry.type())) {
            walkSourceTree(walk, entry.sha(), path, depth + 1);
            return;
        }
        if (GIT_COMMIT_TYPE.equals(entry.type())) {
            throw new ChallengeTemplateNotReadyException("The template tree contains a submodule entry");
        }
        if (!BLOB_TYPE.equals(entry.type())) {
            throw new ChallengeTemplateNotReadyException("The template tree contains an unsupported entry type");
        }
        requireSupportedMode(entry.mode());
        String contentBase64 = readSourceBlob(walk.baseUrl(), walk.token(), walk.slug(), entry.sha(), path);
        rejectLfsPointer(contentBase64);
        if (walk.blobs().putIfAbsent(path, new SourceBlob(path, entry.mode(), contentBase64)) != null) {
            throw new ChallengeTemplateNotReadyException("The template tree contains a duplicate path");
        }
    }

    // Reads one template blob as base64. The git blobs API answers base64, or utf-8 when it returns the text
    // verbatim; an empty file legitimately carries empty content. Any other encoding, or a missing content,
    // cannot be copied faithfully and is refused naming the file so the author can act on it.
    private String readSourceBlob(URI baseUrl, String token, RepositorySlug slug, String blobSha, String path) {
        BlobContent blob = get(baseUrl, BLOB_PATH, token, BLOB_CONTENT_TYPE, slug.owner(), slug.name(), blobSha);
        if (blob == null || blob.content() == null) {
            throw new ChallengeTemplateNotReadyException(
                    "The template file '" + path + "' has no readable content in the Git provider");
        }
        if (BASE64_ENCODING.equalsIgnoreCase(blob.encoding())) {
            return blob.content();
        }
        if (UTF8_ENCODING.equalsIgnoreCase(blob.encoding())) {
            return Base64.getEncoder().encodeToString(blob.content().getBytes(StandardCharsets.UTF_8));
        }
        throw new ChallengeTemplateNotReadyException("The template file '" + path
                + "' cannot be copied: the Git provider returned the unsupported encoding '" + blob.encoding() + "'");
    }

    private static void rejectLfsPointer(String contentBase64) {
        String decoded = new String(Base64.getMimeDecoder().decode(contentBase64), StandardCharsets.UTF_8);
        if (decoded.startsWith(LFS_POINTER_PREFIX)) {
            throw new ChallengeTemplateNotReadyException("The template tree contains an unsupported Git LFS pointer");
        }
    }

    private static void requireSupportedMode(String mode) {
        if (!REGULAR_FILE_MODE.equals(mode) && !EXECUTABLE_FILE_MODE.equals(mode) && !SYMLINK_MODE.equals(mode)) {
            throw new ChallengeTemplateNotReadyException("The template tree contains an unsupported file mode");
        }
    }

    private static void requireSafePath(String path) {
        if (!isPresent(path) || path.startsWith("/") || path.endsWith("/") || path.contains("\\")
                || path.contains("../") || "..".equals(path) || path.contains("/../") || path.endsWith("/..")) {
            throw new ChallengeTemplateNotReadyException("The template tree contains an unsafe path");
        }
    }

    private void requireOwnedRepository(GitHubRepository repository, String organization, String repositoryName,
            String branch, String marker) {
        String expectedFullName = organization + "/" + repositoryName;
        if (repository == null || !Boolean.TRUE.equals(repository.privateRepository())
                || !isPresent(repository.fullName())
                || !expectedFullName.equalsIgnoreCase(repository.fullName())
                || !marker.equals(repository.description())) {
            throw new RepositoryConflictException(
                    "The existing repository is not owned by this attempt or challenge");
        }
        if (isPresent(repository.defaultBranch()) && !branch.equals(repository.defaultBranch())) {
            throw new RepositoryConflictException(
                    "The existing repository default branch does not match the requested branch");
        }
    }

    private static String requireOwnershipMarker(String marker, String prefix) {
        if (!isPresent(marker) || !marker.startsWith(prefix)) {
            throw new WorkspaceNotConfiguredException("The repository ownership marker is required");
        }
        try {
            UUID.fromString(marker.substring(prefix.length()));
        } catch (IllegalArgumentException invalidMarker) {
            throw new WorkspaceNotConfiguredException("The repository ownership marker is not valid", invalidMarker);
        }
        return marker;
    }

    private static void requireImmutableTemplateCommit(String templateCommitSha) {
        if (!isCommitSha(templateCommitSha)) {
            throw new ChallengeTemplateNotReadyException(
                    "An immutable template commit is required to provision the attempt repository");
        }
    }

    private static void requireResolvedDestination(GitCourseConfig config) {
        if (config == null || !isPresent(config.organizationOrGroup()) || !isPresent(config.baseUrl())
                || config.providerType() != GitProviderType.GITHUB) {
            throw new WorkspaceNotConfiguredException(
                    "The cohort workspace Git configuration is not fully resolved");
        }
    }

    private static void requireResolvedGlobalSource(OrganizationGitRepositoryConfig config) {
        if (config == null || config.provider() != GitProviderType.GITHUB || !isPresent(config.organization())
                || config.apiBaseUrl() == null || config.installationId() <= 0) {
            throw new WorkspaceNotConfiguredException(
                    "The institutional template Git configuration is not fully resolved");
        }
    }

    private static URI baseUri(GitCourseConfig config) {
        return URI.create(config.baseUrl());
    }

    private static URI baseUri(OrganizationGitRepositoryConfig config) {
        return config.apiBaseUrl();
    }

    private Optional<GitHubRepository> findRepository(URI baseUrl, String token, String organization,
            String repositoryName) {
        return getOptional(baseUrl, REPOSITORY_PATH, token, REPOSITORY_TYPE, organization, repositoryName);
    }

    private Optional<String> tryHead(URI baseUrl, String token, String organization, String repository,
            String branch) {
        try {
            return Optional.of(headSha(baseUrl, token, organization, repository, branch));
        } catch (ProviderNotFoundException | RepositoryConflictException missingRef) {
            return Optional.empty();
        }
    }

    private String headSha(URI baseUrl, String token, String owner, String repository, String ref) {
        GitHubReference reference = get(baseUrl, HEAD_REF_PATH, token, REFERENCE_TYPE, owner, repository, ref);
        if (reference == null || reference.object() == null || reference.object().sha() == null) {
            throw new ProviderClientException("The Git provider did not return the head of branch " + ref);
        }
        return reference.object().sha();
    }

    private String commitTreeSha(URI baseUrl, String token, RepositorySlug slug, String commitSha) {
        GitHubCommit commit = get(baseUrl, COMMIT_PATH, token, COMMIT_TYPE, slug.owner(), slug.name(), commitSha);
        if (commit == null || commit.tree() == null || commit.tree().sha() == null) {
            throw new ProviderClientException("The Git provider did not return the tree of commit " + commitSha);
        }
        return commit.tree().sha();
    }

    private void assertTemplateReady(URI baseUrl, String token, RepositorySlug template) {
        String reference = template.owner() + "/" + template.name();
        GitHubRepository templateRepository = findRepository(baseUrl, token, template.owner(), template.name())
                .orElseThrow(() -> new ChallengeTemplateNotReadyException(
                        TEMPLATE_REPOSITORY_ERROR + reference + " does not exist"));
        if (!Boolean.TRUE.equals(templateRepository.privateRepository())) {
            throw new ChallengeTemplateNotReadyException(
                    TEMPLATE_REPOSITORY_ERROR + reference + " is not private");
        }
        if (!Boolean.TRUE.equals(templateRepository.template())) {
            throw new ChallengeTemplateNotReadyException(
                    TEMPLATE_REPOSITORY_ERROR + reference + " is not marked as a template");
        }
    }

    /**
     * {@inheritDoc}
     * GitHub generation changes commit identity, so compare complete trees at
     * immutable commits, including modes and nested paths. The template commit
     * is the head of the template's main branch, which carries no tests, so the
     * student tree is compared without them.
     */
    @Override
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig courseConfig,
            CreateWorkspaceCommand command, WorkspaceRepository repository, String templateCommitSha) {
        if (!isCommitSha(templateCommitSha)) {
            throw new ChallengeTemplateNotReadyException("An immutable template commit is required for verification");
        }
        RepositorySlug template = RepositorySlug.of(command.templateRepository());
        RepositorySlug workspace = RepositorySlug.of(repository.httpUrl());
        String subject = workspace.owner() + "/" + workspace.name();
        String token = phase(FLOW_ATTEMPT, PHASE_TOKEN, subject, () -> tokenProvider.installationToken(courseConfig));
        String workspaceCommit = phase(FLOW_ATTEMPT, "verify_workspace_head", subject,
                () -> headSha(token, workspace.owner(), workspace.name(), command.branch()));
        String templateTree = phase(FLOW_ATTEMPT, "verify_template_tree", subject,
                () -> commitTreeSha(token, template, templateCommitSha));
        String workspaceTree = phase(FLOW_ATTEMPT, "verify_workspace_tree", subject,
                () -> commitTreeSha(token, workspace, workspaceCommit));
        if (templateTree.isBlank() || !templateTree.equals(workspaceTree)) {
            throw new ChallengeTemplateNotReadyException("The attempt tree does not match the expected template commit");
        }
        return new VerifiedTemplateSnapshot(templateCommitSha, workspaceCommit, templateTree);
    }

    /**
     * {@inheritDoc}
     * Reads the template commit with the global read-only single-repository
     * token and the destination branch with the cohort read-only token, so the
     * two authorizations never share a token, a host or an organization.
     */
    @Override
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, CreateWorkspaceCommand command,
            WorkspaceRepository repository, String templateCommitSha) {
        requireResolvedDestination(destinationConfig);
        requireResolvedGlobalSource(templateSourceConfig);
        requireImmutableTemplateCommit(templateCommitSha);
        URI destinationBaseUrl = baseUri(destinationConfig);
        URI sourceBaseUrl = baseUri(templateSourceConfig);
        String organization = organization(destinationConfig);
        RepositorySlug template = RepositorySlug.of(command.templateRepository());
        RepositorySlug workspace = RepositorySlug.of(repository.httpUrl());
        String subject = workspace.owner() + "/" + workspace.name();
        String sourceToken = phase(FLOW_ATTEMPT, PHASE_TOKEN, subject,
                () -> tokenProvider.readOnlyScopedInstallationToken(templateSourceConfig, template.owner(),
                        template.name()).token());
        String destinationToken = phase(FLOW_ATTEMPT, PHASE_TOKEN, subject,
                () -> tokenProvider.readOnlyScopedInstallationToken(destinationConfig, organization,
                        workspace.name()).token());
        String workspaceCommit = phase(FLOW_ATTEMPT, "verify_workspace_head", subject,
                () -> headSha(destinationBaseUrl, destinationToken, workspace.owner(), workspace.name(),
                        command.branch()));
        String templateTree = phase(FLOW_ATTEMPT, "verify_template_tree", subject,
                () -> commitTreeSha(sourceBaseUrl, sourceToken, template, templateCommitSha));
        String workspaceTree = phase(FLOW_ATTEMPT, "verify_workspace_tree", subject,
                () -> commitTreeSha(destinationBaseUrl, destinationToken, workspace, workspaceCommit));
        if (templateTree.isBlank() || !templateTree.equals(workspaceTree)) {
            throw new ChallengeTemplateNotReadyException(
                    "The attempt tree does not match the expected template commit");
        }
        return new VerifiedTemplateSnapshot(templateCommitSha, workspaceCommit, templateTree);
    }

    /**
     * {@inheritDoc}
     * The repository is created private, with {@code auto_init} so it has a {@code main} branch,
     * and with no collaborator: the installation is its only writer. A creation that loses a race
     * answers 422 because the name is taken; that run re-reads the repository and reuses it.
     */
    @Override
    public WorkspaceRepository getOrCreatePlatformRepository(GitCourseConfig courseConfig, String repositoryName) {
        String organization = organization(courseConfig);
        String subject = organization + "/" + repositoryName;
        String token = phase(FLOW_ATTEMPT, PHASE_TOKEN, subject, () -> tokenProvider.installationToken(courseConfig));
        Optional<GitHubRepository> existing = phase(FLOW_ATTEMPT, PHASE_REPO_PROBE, subject,
                () -> getOptional(REPOSITORY_PATH, token, REPOSITORY_TYPE, organization, repositoryName));
        GitHubRepository repository;
        if (existing.isPresent()) {
            repository = existing.get();
        } else {
            try {
                repository = phase(FLOW_ATTEMPT, "create_platform", subject, () -> post(
                        ORGANIZATION_REPOSITORIES_PATH, token,
                        new CreateOrganizationRepositoryRequest(repositoryName, true, true),
                        REPOSITORY_TYPE, organization));
            } catch (ProviderUnprocessableException refused) {
                repository = phase(FLOW_ATTEMPT, PHASE_REPO_PROBE, subject,
                        () -> getOptional(REPOSITORY_PATH, token, REPOSITORY_TYPE, organization, repositoryName))
                        .orElseThrow(() -> refused);
            }
        }
        return toWorkspaceRepository(FLOW_ATTEMPT, repository, organization, repositoryName, token);
    }

    /**
     * {@inheritDoc}
     * The token is minted for this repository only, with contents:write, never the global one. The
     * new branch starts from {@code main}; the auto-initialized README is removed unless the snapshot
     * carries its own README.md.
     */
    @Override
    public CommitResult commitToPlatformRepository(GitCourseConfig courseConfig, String repositoryId, String branch,
            List<WorkspaceFile> files, String message) {
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        String token = tokenProvider.scopedInstallationToken(courseConfig, slug.owner(), slug.name());
        boolean carriesReadme = files.stream().anyMatch(file -> AUTO_INIT_README.equals(file.path()));
        List<String> removed = carriesReadme ? List.of() : List.of(AUTO_INIT_README);
        return commitBranchWith(token, slug, new CommitCommand(branch, message, APP_COMMITTER_NAME,
                APP_COMMITTER_EMAIL, files, removed));
    }

    private GitHubRepository generateStudentRepository(String token, String organization, String repositoryName,
            String templateRepository) {
        RepositorySlug template = RepositorySlug.of(templateRepository);
        String subject = organization + "/" + repositoryName;
        phase(FLOW_ATTEMPT, "template_check", subject, () -> assertTemplateReady(token, template));
        return phase(FLOW_ATTEMPT, "generate", subject, () -> post(GENERATE_PATH, token,
                new GenerateRepositoryRequest(organization, repositoryName, null, true, false),
                REPOSITORY_TYPE, template.owner(), template.name()));
    }

    // The challenge template the student repository is generated from must be a
    // real, private, template-marked repository. Validating it here replaces the
    // raw GitHub error (404/422) with a domain failure that names what is
    // missing, so a misconfigured template never reaches the generate call.
    private void assertTemplateReady(String token, RepositorySlug template) {
        String reference = template.owner() + "/" + template.name();
        GitHubRepository templateRepository = getOptional(REPOSITORY_PATH, token, REPOSITORY_TYPE,
                template.owner(), template.name())
                .orElseThrow(() -> new ChallengeTemplateNotReadyException(
                        TEMPLATE_REPOSITORY_ERROR + reference + " does not exist"));
        if (!Boolean.TRUE.equals(templateRepository.privateRepository())) {
            throw new ChallengeTemplateNotReadyException(
                    TEMPLATE_REPOSITORY_ERROR + reference + " is not private");
        }
        if (!Boolean.TRUE.equals(templateRepository.template())) {
            throw new ChallengeTemplateNotReadyException(
                    TEMPLATE_REPOSITORY_ERROR + reference + " is not marked as a template");
        }
    }

    /**
     * {@inheritDoc}
     * The generated template repository is marked as a template and the sha of
     * the head of its default branch is recorded in the reference. The GitHub
     * generate call does not accept a ref, so that sha is traceability of the
     * base version and not a pin of it.
     */
    @Override
    public WorkspaceRepository createTemplateRepository(GitCourseConfig courseConfig,
            CreateTemplateCommand command) {
        String organization = command.organization();
        String repositoryName = command.repositoryName();
        String subject = organization + "/" + repositoryName;
        String token = phase(FLOW_CHALLENGE, PHASE_TOKEN, subject, () -> tokenProvider.installationToken(courseConfig));
        // A retry must not fail because the template repository of a previous,
        // interrupted run is already there: reuse it instead of asking GitHub to
        // generate it again, which answers 422 "name already exists on this account".
        Optional<GitHubRepository> existing = phase(FLOW_CHALLENGE, PHASE_REPO_PROBE, subject,
                () -> getOptional(REPOSITORY_PATH, token, REPOSITORY_TYPE, organization, repositoryName));
        if (existing.isPresent()) {
            // The interrupted run may have failed exactly at the marking, which
            // is retryable, so the reuse ensures the marking before the
            // repository is called ready instead of reaching READY unmarked.
            ensureMarkedAsTemplate(token, organization, repositoryName, existing.get());
            awaitCopiedTestsBranch(command, token);
            return toWorkspaceRepository(FLOW_CHALLENGE, existing.get(), organization, repositoryName, token);
        }
        RepositorySlug base = RepositorySlug.of(command.baseTemplateRepository());
        GitHubRepository generated;
        try {
            generated = phase(FLOW_CHALLENGE, "generate", subject, () -> post(GENERATE_PATH, token,
                    new GenerateRepositoryRequest(organization, repositoryName,
                            command.description(), true, true),
                    REPOSITORY_TYPE, base.owner(), base.name()));
        } catch (ProviderUnprocessableException refused) {
            // An overlapping or interrupted run may have created the repository
            // between the probe and the generate call: GitHub then answers 422
            // "name already exists on this account". Re-probe; the repository that
            // exists now is the one that run created, so it is reused (and marked)
            // like a repository found by the first probe. A genuine rejection (the
            // name is still free) keeps propagating.
            GitHubRepository raced = phase(FLOW_CHALLENGE, PHASE_REPO_PROBE, subject,
                    () -> getOptional(REPOSITORY_PATH, token, REPOSITORY_TYPE, organization, repositoryName))
                    .orElseThrow(() -> refused);
            ensureMarkedAsTemplate(token, organization, repositoryName, raced);
            awaitCopiedTestsBranch(command, token);
            return toWorkspaceRepository(FLOW_CHALLENGE, raced, organization, repositoryName, token);
        }
        String defaultBranch = defaultBranchOf(generated);
        String headCommitSha = markAsTemplateWhileAwaitingHead(token, organization, repositoryName, defaultBranch);
        awaitCopiedTestsBranch(command, token);
        return new WorkspaceRepository(
                repositoryId(generated, organization, repositoryName),
                generated.htmlUrl(), defaultBranch, headCommitSha);
    }

    /**
     * {@inheritDoc}
     * Creates the template in the institutional organization resolved by Backoffice,
     * with only the pinned global authorization. An existing repository is
     * reused only when its exact ownership marker, owner, name and privacy
     * match; a foreign or divergent repository fails closed.
     */
    @Override
    public WorkspaceRepository createTemplateRepository(OrganizationGitRepositoryConfig globalConfig,
            CreateTemplateCommand command) {
        requireResolvedGlobalSource(globalConfig);
        String marker = requireOwnershipMarker(command.ownershipMarker(), TEMPLATE_MARKER_PREFIX);
        String organization = globalConfig.organization();
        String repositoryName = command.repositoryName();
        if (!organization.equalsIgnoreCase(command.organization())) {
            throw new WorkspaceNotConfiguredException(
                    "The template organization must be the institutional organization resolved by Backoffice");
        }
        RepositorySlug base = RepositorySlug.of(command.baseTemplateRepository());
        if (!organization.equalsIgnoreCase(base.owner())) {
            throw new WorkspaceNotConfiguredException(
                    "The base template must belong to the institutional organization resolved by Backoffice");
        }
        URI baseUrl = baseUri(globalConfig);
        String subject = organization + "/" + repositoryName;
        String token = phase(FLOW_CHALLENGE, PHASE_TOKEN, subject,
                () -> tokenProvider.templateSourceInstallationToken(globalConfig));
        Optional<GitHubRepository> existing = phase(FLOW_CHALLENGE, PHASE_REPO_PROBE, subject,
                () -> findRepository(baseUrl, token, organization, repositoryName));
        if (existing.isPresent()) {
            requireOwnedRepository(existing.get(), organization, repositoryName, DEFAULT_BRANCH, marker);
            ensureMarkedAsTemplate(baseUrl, token, organization, repositoryName, existing.get());
            String head = phase(FLOW_CHALLENGE, PHASE_HEAD_WAIT, subject,
                    () -> awaitGeneratedHeadSha(FLOW_CHALLENGE, baseUrl, token, organization, repositoryName,
                            DEFAULT_BRANCH));
            awaitCopiedTestsBranch(command, baseUrl, token, organization, repositoryName);
            return new WorkspaceRepository(repositoryId(existing.get(), organization, repositoryName),
                    existing.get().htmlUrl(), DEFAULT_BRANCH, head);
        }
        GitHubRepository generated;
        try {
            generated = phase(FLOW_CHALLENGE, "generate", subject, () -> post(baseUrl, GENERATE_PATH, token,
                    new GenerateRepositoryRequest(organization, repositoryName, marker, true, true),
                    REPOSITORY_TYPE, base.owner(), base.name()));
        } catch (ProviderUnprocessableException refused) {
            GitHubRepository raced = phase(FLOW_CHALLENGE, PHASE_REPO_PROBE, subject,
                    () -> findRepository(baseUrl, token, organization, repositoryName)).orElseThrow(() -> refused);
            requireOwnedRepository(raced, organization, repositoryName, DEFAULT_BRANCH, marker);
            ensureMarkedAsTemplate(baseUrl, token, organization, repositoryName, raced);
            String head = phase(FLOW_CHALLENGE, PHASE_HEAD_WAIT, subject,
                    () -> awaitGeneratedHeadSha(FLOW_CHALLENGE, baseUrl, token, organization, repositoryName,
                            DEFAULT_BRANCH));
            awaitCopiedTestsBranch(command, baseUrl, token, organization, repositoryName);
            return new WorkspaceRepository(repositoryId(raced, organization, repositoryName),
                    raced.htmlUrl(), DEFAULT_BRANCH, head);
        }
        String defaultBranch = defaultBranchOf(generated);
        if (!DEFAULT_BRANCH.equals(defaultBranch)) {
            throw new ChallengeTemplateNotReadyException(
                    "The generated template does not expose the expected default branch");
        }
        requireOwnedRepository(generated, organization, repositoryName, defaultBranch, marker);
        ensureMarkedAsTemplate(baseUrl, token, organization, repositoryName, generated);
        String head = phase(FLOW_CHALLENGE, PHASE_HEAD_WAIT, subject,
                () -> awaitGeneratedHeadSha(FLOW_CHALLENGE, baseUrl, token, organization, repositoryName,
                        defaultBranch));
        awaitCopiedTestsBranch(command, baseUrl, token, organization, repositoryName);
        return new WorkspaceRepository(repositoryId(generated, organization, repositoryName),
                generated.htmlUrl(), defaultBranch, head);
    }

    // GitHub copies the other branches of a template after it answers the generate call, so the head of the default
    // branch can exist before the tests branch does. A caller that then creates the missing branch from main would
    // leave the challenge without its private tests. When the base ships a tests branch, wait for the copy with the
    // same budget and backoff as the head wait; a branch that does not appear in time is a retryable failure.
    private void awaitCopiedTestsBranch(CreateTemplateCommand command, String token) {
        if (command.awaitTestsBranch()) {
            awaitCopiedBranch(command.organization() + "/" + command.repositoryName(),
                    () -> headSha(token, command.organization(), command.repositoryName(), TESTS_BRANCH));
        }
    }

    private void awaitCopiedTestsBranch(CreateTemplateCommand command, URI baseUrl, String token,
            String organization, String repositoryName) {
        if (command.awaitTestsBranch()) {
            awaitCopiedBranch(organization + "/" + repositoryName,
                    () -> headSha(baseUrl, token, organization, repositoryName, TESTS_BRANCH));
        }
    }

    private void awaitCopiedBranch(String subject, Supplier<String> head) {
        RuntimeException[] notCopiedYet = {null};
        pollUntil(() -> {
            try {
                return Optional.of(head.get());
            } catch (RepositoryConflictException | ProviderNotFoundException missing) {
                notCopiedYet[0] = missing;
                return Optional.empty();
            }
        }, PollObserver.NONE, "the " + TESTS_BRANCH + " branch of " + subject,
                () -> new ProviderTransientException("The " + TESTS_BRANCH + " branch of the base template was"
                        + " not copied into " + subject + " in time", notCopiedYet[0]));
    }

    private void ensureMarkedAsTemplate(URI baseUrl, String token, String organization, String repositoryName,
            GitHubRepository repository) {
        if (!Boolean.TRUE.equals(repository.privateRepository())) {
            throw new RepositoryConflictException("The existing template repository is not private");
        }
        if (!Boolean.TRUE.equals(repository.template())) {
            patch(baseUrl, REPOSITORY_PATH, token, new PatchRepositoryRequest(true), REPOSITORY_TYPE,
                    organization, repositoryName);
        }
    }

    private String awaitGeneratedHeadSha(String flow, URI baseUrl, String token, String owner, String repository,
            String ref) {
        return awaitHead(flow, owner, repository, () -> headSha(baseUrl, token, owner, repository, ref));
    }

    private String awaitHead(String flow, String owner, String repository, Supplier<String> head) {
        RuntimeException[] notReadyYet = {null};
        return pollUntil(() -> {
            try {
                return Optional.of(head.get());
            } catch (RepositoryConflictException | ProviderNotFoundException notReady) {
                notReadyYet[0] = notReady;
                return Optional.empty();
            }
        }, (polls, waited, converged) -> timings.headWait(flow, owner + "/" + repository, polls, waited, converged),
                "the head of " + owner + "/" + repository, () -> notReadyYet[0]);
    }

    // Marking the repository as a template and waiting for its head are
    // independent calls on the same repository, so they overlap: the marking
    // costs no extra time unless it is the slower of the two. A failure of
    // either one still fails the creation, exactly as when they ran in turn.
    private String markAsTemplateWhileAwaitingHead(String token, String organization, String repositoryName,
            String defaultBranch) {
        String subject = organization + "/" + repositoryName;
        Runnable marking = () -> markAsTemplate(token, organization, repositoryName);
        if (!properties.isTemplatePatchParallel()) {
            marking.run();
            return phase(FLOW_CHALLENGE, PHASE_HEAD_WAIT, subject,
                    () -> awaitGeneratedHeadSha(FLOW_CHALLENGE, token, organization, repositoryName, defaultBranch));
        }
        Map<String, String> context = MDC.getCopyOfContextMap();
        CompletableFuture<Void> marked = CompletableFuture.runAsync(() -> {
            if (context != null) {
                MDC.setContextMap(context);
            }
            try {
                marking.run();
            } finally {
                MDC.clear();
            }
        }, auxiliaryPool);
        String head;
        try {
            head = phase(FLOW_CHALLENGE, PHASE_HEAD_WAIT, subject,
                    () -> awaitGeneratedHeadSha(FLOW_CHALLENGE, token, organization, repositoryName, defaultBranch));
        } catch (RuntimeException headFailure) {
            try {
                marked.join();
            } catch (CompletionException markingFailure) {
                headFailure.addSuppressed(markingFailure.getCause());
            }
            throw headFailure;
        }
        try {
            marked.join();
        } catch (CompletionException markingFailure) {
            Throwable cause = markingFailure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new ProviderTransientException("Marking the repository as a template failed", cause);
        }
        return head;
    }

    // The repository GET that found the reusable repository carries its current
    // marking, so only one the provider reports as not a template needs the
    // patch. The call is the one of the fresh path, so a failure aborts the
    // creation with the same typed provider exception and never reaches READY.
    private void ensureMarkedAsTemplate(String token, String organization, String repositoryName,
            GitHubRepository repository) {
        if (Boolean.TRUE.equals(repository.template())) {
            return;
        }
        markAsTemplate(token, organization, repositoryName);
    }

    private void markAsTemplate(String token, String organization, String repositoryName) {
        phase(FLOW_CHALLENGE, "template_patch", organization + "/" + repositoryName,
                () -> patch(REPOSITORY_PATH, token, new PatchRepositoryRequest(true), REPOSITORY_TYPE,
                        organization, repositoryName));
    }

    /**
     * {@inheritDoc}
     * Retrying a conflict is {@code WorkspaceService}'s job: it owns the
     * attempt lock the retry runs under, so it is not duplicated here.
     */
    @Override
    public CommitResult commitCode(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        return commitOnce(token, slug, command);
    }

    /**
     * Commits branch content, creating an absent branch from {@code main}.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider repository identifier
     * @param command the branch commit
     * @return the resulting commit
     */
    @Override
    public CommitResult commitBranch(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
        String token = tokenProvider.installationToken(courseConfig);
        return commitBranchWith(token, RepositorySlug.of(repositoryId), command);
    }

    /**
     * Commits to a branch with a given token, creating an absent branch from {@code main}.
     * @param token the credential of the commit, global or restricted to the repository
     * @param slug the repository
     * @param command the branch commit
     * @return the resulting commit
     */
    private CommitResult commitBranchWith(String token, RepositorySlug slug, CommitCommand command) {
        try {
            return commitOnce(token, slug, command);
        } catch (ProviderNotFoundException missingBranch) {
            String mainHead = headSha(token, slug.owner(), slug.name(), DEFAULT_BRANCH);
            post(CREATE_REF_PATH, token,
                    new CreateReferenceRequest(HEADS_PREFIX + command.branch(), mainHead),
                    REFERENCE_TYPE, slug.owner(), slug.name());
            return commitOnce(token, slug, command);
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<WorkspaceFile> getFiles(GitCourseConfig courseConfig, String repositoryId, String ref,
            boolean includeTestArtifacts) {
        String editorRoot = editorRoot();
        return readBlobs(courseConfig, repositoryId, ref,
                entry -> isEditorFile(entry, editorRoot, includeTestArtifacts));
    }

    /** {@inheritDoc} */
    @Override
    public boolean supportsSubmissionRead() {
        return true;
    }

    /** {@inheritDoc} */
    @Override
    public List<WorkspaceFile> getSubmissionFiles(GitCourseConfig config, String repositoryId, String submittedSha) {
        if (!isCommitSha(submittedSha)) {
            throw new WorkspaceNotConfiguredException("A frozen commit is required for submission review");
        }
        String root = editorRoot();
        return readBlobs(config, repositoryId, submittedSha, entry -> entry != null
                && BLOB_TYPE.equals(entry.type()) && ("100644".equals(entry.mode()) || "100755".equals(entry.mode()))
                && AttemptSubmissionQueryService.safePath(root, entry.path()), true);
    }

    /**
     * {@inheritDoc}
     * Only full commit shas are compared, so the diff never follows a moving branch.
     */
    @Override
    public SubmissionDiff compareSubmission(GitCourseConfig config, String repositoryId, String baseSha,
            String headSha) {
        if (!isCommitSha(baseSha) || !isCommitSha(headSha)) {
            throw new WorkspaceNotConfiguredException("Full commit shas are required for the submission diff");
        }
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        String token = tokenProvider.installationToken(config);
        GitHubCompare compare = get(COMPARE_PATH, token, COMPARE_TYPE, slug.owner(), slug.name(), baseSha, headSha);
        return submissionDiffOf(compare, editorRoot());
    }

    private static SubmissionDiff submissionDiffOf(GitHubCompare compare, String root) {
        List<GitHubCompareFile> files = compare == null || compare.files() == null ? List.of() : compare.files();
        List<SubmissionFileChange> allowed = new ArrayList<>();
        for (GitHubCompareFile file : files) {
            SubmissionFileChangeStatus status = submissionStatusOf(file.status());
            if (status == null || !AttemptSubmissionQueryService.safePath(root, file.filename())) {
                continue;
            }
            String previousPath = null;
            SubmissionFileChangeStatus reported = status;
            boolean hiddenRename = false;
            if (status == SubmissionFileChangeStatus.RENAMED) {
                if (AttemptSubmissionQueryService.safePath(root, file.previousFilename())) {
                    previousPath = file.previousFilename();
                } else {
                    reported = SubmissionFileChangeStatus.ADDED;
                    hiddenRename = true;
                }
            }
            // A rename patch from a hidden previous file may carry its lines, so it is dropped.
            String patch = hiddenRename ? null : file.patch();
            allowed.add(new SubmissionFileChange(file.filename(), previousPath, reported,
                    file.additions(), file.deletions(), patch));
        }
        return new SubmissionDiff(allowed, files.size() >= MAX_COMPARE_FILES);
    }

    private static SubmissionFileChangeStatus submissionStatusOf(String status) {
        if (status == null) {
            return null;
        }
        return switch (status) {
            case "added", "copied" -> SubmissionFileChangeStatus.ADDED;
            case "modified", "changed" -> SubmissionFileChangeStatus.MODIFIED;
            case "removed" -> SubmissionFileChangeStatus.REMOVED;
            case "renamed" -> SubmissionFileChangeStatus.RENAMED;
            default -> null;
        };
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<WorkspaceFile> getRepositoryFiles(GitCourseConfig courseConfig, String repositoryId, String ref) {
        return readBlobs(courseConfig, repositoryId, ref, entry -> entry != null
                && BLOB_TYPE.equals(entry.type())
                && entry.path() != null);
    }

    /**
     * {@inheritDoc}
     * Only a full commit sha is accepted, so the listing is immutable and cacheable. A truncated listing raises
     * {@link GitTreeTruncatedException}.
     */
    @Override
    public List<GitTreeEntry> listTree(GitCourseConfig courseConfig, String repositoryId, String commitSha) {
        if (!isCommitSha(commitSha)) {
            throw new WorkspaceNotConfiguredException("A full commit sha is required to list a tree");
        }
        String token = tokenProvider.installationToken(courseConfig);
        TreeListing listing = readTreeListing(token, RepositorySlug.of(repositoryId), commitSha);
        if (listing == null || listing.tree() == null) {
            return List.of();
        }
        return listing.tree().stream()
                .filter(entry -> entry != null && entry.path() != null && !TREE_TYPE.equals(entry.type()))
                .map(entry -> new GitTreeEntry(entry.path(), entry.mode(), entry.type(), entry.size(), entry.sha()))
                .toList();
    }

    /**
     * {@inheritDoc}
     * Reads the blobs concurrently on the blob pool, through a cache of raw bytes by blob sha; an entry whose listed
     * size exceeds the limit is not read.
     */
    @Override
    public Map<String, byte[]> readBlobs(GitCourseConfig courseConfig, String repositoryId, String commitSha,
            List<GitTreeEntry> entries, int maxBytesPerBlob) {
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        List<GitTreeEntry> wanted = entries.stream()
                .filter(entry -> entry.isRegularFile() && entry.blobSha() != null
                        && (entry.sizeBytes() == null || entry.sizeBytes() <= maxBytesPerBlob))
                .toList();
        List<byte[]> read = readAll(wanted.stream()
                .<Supplier<byte[]>>map(entry -> () -> cachedBlobBytes(token, slug, entry.blobSha())).toList());
        Map<String, byte[]> contents = new LinkedHashMap<>();
        for (int i = 0; i < wanted.size(); i++) {
            if (read.get(i).length <= maxBytesPerBlob) {
                contents.put(wanted.get(i).path(), read.get(i));
            }
        }
        return contents;
    }

    // A blob sha is a content address, so its bytes never change and repeated validations of unchanged files
    // do not read them again. The cache keeps its own copy: a byte[] is mutable, so it is cloned on put and on get.
    private byte[] cachedBlobBytes(String token, RepositorySlug slug, String blobSha) {
        String key = slug.owner() + "/" + slug.name() + "@" + blobSha;
        Optional<byte[]> cached = blobBytesCache.get(key);
        if (cached.isPresent()) {
            return cached.get().clone();
        }
        byte[] bytes = blobBytes(token, slug, blobSha);
        blobBytesCache.put(key, bytes.clone());
        return bytes;
    }

    private byte[] blobBytes(String token, RepositorySlug slug, String blobSha) {
        BlobContent blob = get(BLOB_PATH, token, BLOB_CONTENT_TYPE, slug.owner(), slug.name(), blobSha);
        if (blob == null || blob.content() == null) {
            return new byte[0];
        }
        return BASE64_ENCODING.equalsIgnoreCase(blob.encoding())
                ? Base64.getMimeDecoder().decode(blob.content())
                : blob.content().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * {@inheritDoc}
     * A full commit sha is used as is; any other reference is read as a branch head.
     */
    @Override
    public ResolvedGitRef resolveRef(GitCourseConfig courseConfig, String repositoryId, String ref) {
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        String commitSha = isCommitSha(ref)
                ? ref : headSha(token, slug.owner(), slug.name(), ref);
        return new ResolvedGitRef(commitSha, commitTreeSha(token, slug, commitSha));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean supportsPreparedRefUpdate() {
        return true;
    }

    /**
     * {@inheritDoc}
     * It reads every page of the branch listing and refuses a repository that
     * exceeds the bounded page budget instead of returning a truncated map.
     */
    @Override
    public List<GitBranchRef> listBranchRefs(GitCourseConfig courseConfig, String repositoryId) {
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        List<GitBranchRef> refs = new ArrayList<>();
        for (int page = 1; page <= MAX_REF_PAGES; page++) {
            List<GitHubBranch> listing = get(LIST_REFS_PATH, token, BRANCH_LIST_TYPE,
                    slug.owner(), slug.name(), REF_PAGE_SIZE, page);
            if (listing == null || listing.isEmpty()) {
                return List.copyOf(refs);
            }
            listing.forEach(branch -> {
                if (branch != null && branch.name() != null && branch.commit() != null
                        && branch.commit().sha() != null) {
                    refs.add(new GitBranchRef(HEADS_PREFIX + branch.name(), branch.commit().sha()));
                }
            });
            if (listing.size() < REF_PAGE_SIZE) {
                return List.copyOf(refs);
            }
        }
        throw new ProviderClientException("The repository has more branches than the configured listing budget");
    }

    /**
     * {@inheritDoc}
     * The commit object is created without moving the branch, so the caller can
     * journal the candidate before the compare-and-swap ref update.
     */
    @Override
    public PreparedCommit prepareCommit(GitCourseConfig courseConfig, String repositoryId, String baseRef,
            CommitCommand command) {
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        String baseSha = isCommitSha(baseRef)
                ? baseRef : headSha(token, slug.owner(), slug.name(), baseRef);
        return prepareOnBase(token, slug, command, baseSha);
    }

    /**
     * {@inheritDoc}
     * Applies the expected-old SHA atomically through Smart HTTP receive-pack.
     * The preliminary head probe gives an early conflict; the receive-pack old
     * SHA protects the subsequent write against external concurrent changes.
     */
    @Override
    public CommitResult updateRefCas(GitCourseConfig courseConfig, String repositoryId, String branch,
            String expectedOldSha, String newSha) {
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        requireExactHead(token, slug, branch, expectedOldSha);
        refCasClient.update(gitBaseUrl, slug.owner() + "/" + slug.name(), token,
                HEADS_PREFIX + branch, expectedOldSha, newSha);
        return new CommitResult(newSha == null ? expectedOldSha : newSha, branch, Instant.now());
    }

    private void requireExactHead(String token, RepositorySlug slug, String branch, String expectedOldSha) {
        Optional<GitHubReference> current = getOptional(HEAD_REF_PATH, token, REFERENCE_TYPE,
                slug.owner(), slug.name(), branch);
        String currentSha = current.map(GitHubReference::object).map(GitHubObject::sha).orElse(null);
        if (isZero(expectedOldSha) ? currentSha != null : !Objects.equals(expectedOldSha, currentSha)) {
            throw new RepositoryConflictException("The branch " + branch
                    + " does not point at the observed base; fetch and retry");
        }
    }

    private static boolean isZero(String sha) {
        return sha == null || sha.isBlank() || sha.chars().allMatch(character -> character == '0');
    }

    /**
     * {@inheritDoc}
     * The branch is created at the head of the source branch with a single
     * reference creation, and an existing branch is only probed, never moved.
     * Creation is idempotent: when the provider refuses it with a 422 because
     * the reference appeared meanwhile ("Reference already exists", for
     * instance a concurrent creation or a branch copied by the generate call),
     * the reference is probed again and its existence counts as success. A
     * refusal while the reference is still missing, like any other failure,
     * keeps propagating.
     */
    @Override
    public void ensureBranch(GitCourseConfig courseConfig, String repositoryId, String branch, String sourceBranch) {
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        if (getOptional(HEAD_REF_PATH, token, REFERENCE_TYPE, slug.owner(), slug.name(), branch).isPresent()) {
            return;
        }
        String sourceHead = headSha(token, slug.owner(), slug.name(), sourceBranch);
        try {
            post(CREATE_REF_PATH, token, new CreateRefRequest(HEADS_PREFIX + branch, sourceHead),
                    REFERENCE_TYPE, slug.owner(), slug.name());
        } catch (ProviderUnprocessableException refused) {
            if (getOptional(HEAD_REF_PATH, token, REFERENCE_TYPE, slug.owner(), slug.name(), branch).isEmpty()) {
                throw refused;
            }
            LOG.info("Branch {} of {} already existed when it was created, treating it as ensured",
                    branch, repositoryId);
        }
    }

    private List<WorkspaceFile> readBlobs(GitCourseConfig courseConfig, String repositoryId, String ref,
            Predicate<TreeEntry> wanted) {
        return readBlobs(courseConfig, repositoryId, ref, wanted, false);
    }

    private List<WorkspaceFile> readBlobs(GitCourseConfig courseConfig, String repositoryId, String ref,
            Predicate<TreeEntry> wanted, boolean submissionReview) {
        Optional<SubmissionReviewBudget> budget = submissionReview ? Optional.of(new SubmissionReviewBudget(
                properties.getSubmissionMaxFiles(), properties.getSubmissionMaxFileBytes(),
                properties.getSubmissionMaxTotalBytes()))
                : Optional.empty();
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        TreeListing listing = readTreeListing(token, slug, ref);
        List<TreeEntry> wantedEntries = new ArrayList<>();
        if (listing != null && listing.tree() != null) {
            for (TreeEntry entry : listing.tree()) {
                if (wanted.test(entry)) {
                    wantedEntries.add(entry);
                }
            }
        }
        // A budgeted review must stop fetching as soon as a limit is crossed,
        // so it keeps the strictly sequential, interleaved accounting.
        if (budget.isPresent()) {
            List<WorkspaceFile> files = new ArrayList<>();
            for (TreeEntry entry : wantedEntries) {
                budget.get().requireFileSlot();
                String content = readBlob(token, slug, entry.sha());
                budget.get().accept(content);
                files.add(new WorkspaceFile(entry.path(), content));
            }
            return files;
        }
        List<BlobRead<String>> reads = new ArrayList<>();
        for (TreeEntry entry : wantedEntries) {
            reads.add(startBlobRead(token, slug, entry.sha()));
        }
        List<WorkspaceFile> files = new ArrayList<>();
        try {
            for (int i = 0; i < reads.size(); i++) {
                files.add(new WorkspaceFile(wantedEntries.get(i).path(), reads.get(i).await()));
            }
        } catch (RuntimeException failure) {
            reads.forEach(BlobRead::cancel);
            throw failure;
        }
        return files;
    }

    // The listing of a branch moves, so only a listing addressed by a commit
    // sha is cached. A branch that happens to be named like a full sha would be
    // resolved by GitHub as the sha anyway.
    private TreeListing readTreeListing(String token, RepositorySlug slug, String ref) {
        boolean immutable = isCommitSha(ref);
        String key = slug.owner() + "/" + slug.name() + "@" + ref;
        if (immutable) {
            Optional<TreeListing> cached = treeListingCache.get(key);
            if (cached.isPresent()) {
                return cached.get();
            }
        }
        TreeListing listing = get(TREE_PATH, token, TREE_LISTING_TYPE, slug.owner(), slug.name(), ref);
        if (listing != null && Boolean.TRUE.equals(listing.truncated())) {
            throw new GitTreeTruncatedException(
                    "The repository tree listing is truncated and cannot be read completely");
        }
        if (immutable && listing != null) {
            treeListingCache.put(key, listing);
        }
        return listing;
    }

    private static boolean isCommitSha(String ref) {
        return ref != null && ref.matches("[0-9a-fA-F]{40}");
    }

    private BlobRead<String> startBlobRead(String token, RepositorySlug slug, String blobSha) {
        return startPooled(() -> readBlob(token, slug, blobSha));
    }

    private <T> BlobRead<T> startPooled(Supplier<T> read) {
        if (blobPool == null) {
            return new BlobRead<>(read, null);
        }
        Map<String, String> context = MDC.getCopyOfContextMap();
        Future<T> future = blobPool.submit(() -> {
            if (context != null) {
                MDC.setContextMap(context);
            }
            try {
                return read.get();
            } finally {
                MDC.clear();
            }
        });
        return new BlobRead<>(null, future);
    }

    private <T> List<T> readAll(List<Supplier<T>> reads) {
        List<BlobRead<T>> started = new ArrayList<>();
        List<T> results = new ArrayList<>();
        try {
            reads.forEach(read -> started.add(startPooled(read)));
            for (BlobRead<T> read : started) {
                results.add(read.await());
            }
        } catch (RuntimeException failure) {
            started.forEach(BlobRead::cancel);
            throw failure;
        }
        return results;
    }
    /**
     * A blob read that either runs when it is awaited (sequential mode) or is
     * already running on the pool.
     * @param <T> the type the read produces
     */
    private static final class BlobRead<T> {

        /** Read that runs when it is awaited, or null when it runs on the pool. */
        private final Supplier<T> inline;

        /** Read already running on the pool, or null in sequential mode. */
        private final Future<T> pending;

        BlobRead(Supplier<T> inlineRead, Future<T> pooledRead) {
            this.inline = inlineRead;
            this.pending = pooledRead;
        }

        T await() {
            if (pending == null) {
                return inline.get();
            }
            try {
                return pending.get();
            } catch (InterruptedException interruption) {
                Thread.currentThread().interrupt();
                throw new ProviderTransientException("The blob read was interrupted", interruption);
            } catch (CancellationException cancelled) {
                throw new ProviderTransientException("The blob read was cancelled", cancelled);
            } catch (ExecutionException failure) {
                Throwable cause = failure.getCause();
                if (cause instanceof RuntimeException runtime) {
                    throw runtime;
                }
                if (cause instanceof Error error) {
                    throw error;
                }
                throw new ProviderTransientException("The blob read failed", cause);
            }
        }

        void cancel() {
            if (pending != null) {
                pending.cancel(true);
            }
        }
    }

    /**
     * Names the daemon threads of a pool, so a thread dump tells them apart.
     */
    private static final class NamedDaemonThreads implements ThreadFactory {

        /** Numbers the threads of the pool. */
        private final AtomicInteger sequence = new AtomicInteger();

        /** Prefix of the thread names. */
        private final String prefix;

        NamedDaemonThreads(String namePrefix) {
            this.prefix = namePrefix;
        }

        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(task, prefix + sequence.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        }
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public List<CommitSummary> getCommitHistory(GitCourseConfig courseConfig, String repositoryId, String ref, int limit) {
        String token = tokenProvider.installationToken(courseConfig);
        RepositorySlug slug = RepositorySlug.of(repositoryId);
        List<HistoryCommit> commits = get(COMMITS_PATH, token, HISTORY_TYPE,
                slug.owner(), slug.name(), ref, clampPageSize(limit));
        List<CommitSummary> summaries = new ArrayList<>();
        if (commits != null) {
            for (HistoryCommit commit : commits) {
                summaries.add(toCommitSummary(commit));
            }
        }
        return summaries;
    }

    /**
     * {@inheritDoc}
     * The repository is re-read with the cohort authorization. Its organization,
     * name, exact ownership marker and, when known, provider identity must match;
     * an unknown ownership never deletes. A repository with no references is the
     * untouched result of an interrupted creation and is deleted. With a bound
     * persisted generated head, only the single delivery branch at exactly that
     * commit is accepted; any other branch, tag, head or unknown head preserves it.
     */
    @Override
    public StudentRepositoryCleanupResult deleteOwnedStudentRepository(GitCourseConfig courseConfig,
            String repositoryName, String expectedOwnershipMarker, String expectedProviderRepositoryId,
            String expectedHeadSha) {
        requireResolvedDestination(courseConfig);
        String organization = organization(courseConfig);
        URI baseUrl = baseUri(courseConfig);
        String token = tokenProvider.installationToken(courseConfig);
        Optional<GitHubRepository> found = getOptional(baseUrl, REPOSITORY_PATH, token, REPOSITORY_TYPE,
                organization, repositoryName);
        if (found.isEmpty()) {
            return StudentRepositoryCleanupResult.absent();
        }
        GitHubRepository repository = found.get();
        String providerId = repositoryId(repository, organization, repositoryName);
        if (!ownedAttemptRepository(repository, organization, repositoryName, expectedOwnershipMarker,
                expectedProviderRepositoryId, providerId)) {
            return StudentRepositoryCleanupResult.preserved(
                    StudentRepositoryCleanupResult.OWNERSHIP_UNPROVEN, providerId);
        }
        List<GitHubReference> refs = get(baseUrl, LIST_ALL_REFS_PATH, token, ALL_REFS_TYPE,
                organization, repositoryName);
        if (refs == null) {
            // Missing or malformed reference evidence never authorizes destruction.
            return StudentRepositoryCleanupResult.preserved(StudentRepositoryCleanupResult.OWNERSHIP_UNPROVEN,
                    providerId);
        }
        if (!refs.isEmpty() && !onlyProvisionedDelivery(refs, expectedHeadSha)) {
            return StudentRepositoryCleanupResult.preserved(StudentRepositoryCleanupResult.HAS_STUDENT_WORK,
                    providerId);
        }
        delete(baseUrl, REPOSITORY_PATH, token, organization, repositoryName);
        return StudentRepositoryCleanupResult.deleted(providerId);
    }

    private static boolean ownedAttemptRepository(GitHubRepository repository, String organization,
            String repositoryName, String expectedOwnershipMarker, String expectedProviderRepositoryId,
            String providerId) {
        if (repository == null || !isPresent(repository.fullName()) || !isPresent(expectedOwnershipMarker)
                || !expectedOwnershipMarker.equals(repository.description())) {
            return false;
        }
        RepositorySlug slug = RepositorySlug.of(repository.fullName());
        return organization.equals(slug.owner()) && repositoryName.equals(slug.name())
                && (expectedProviderRepositoryId == null || expectedProviderRepositoryId.equals(providerId));
    }

    private static boolean onlyProvisionedDelivery(List<GitHubReference> refs, String expectedHeadSha) {
        if (expectedHeadSha == null || refs.size() != 1) {
            return false;
        }
        GitHubReference ref = refs.getFirst();
        return ref != null && "refs/heads/main".equals(ref.ref()) && ref.object() != null
                && expectedHeadSha.equals(ref.object().sha());
    }

    /**
     * {@inheritDoc}
     * The installation token provider is the collaborator that actually owns the
     * pre-flight check, so the adapter only delegates to it.
     */
    @Override
    public WorkspaceGitStatus checkStatus(GitCourseConfig courseConfig) {
        return tokenProvider.checkInstallation(courseConfig);
    }

    private CommitResult commitOnce(String token, RepositorySlug slug, CommitCommand command) {
        PreparedCommit prepared = prepareOnBase(token, slug, command,
                headSha(token, slug.owner(), slug.name(), command.branch()));
        patch(UPDATE_REF_PATH, token, new UpdateRefRequest(prepared.commitSha(), false), REFERENCE_TYPE,
                slug.owner(), slug.name(), command.branch());
        return new CommitResult(prepared.commitSha(), command.branch(), Instant.now());
    }

    private PreparedCommit prepareOnBase(String token, RepositorySlug slug, CommitCommand command, String baseSha) {
        String baseTree = commitTreeSha(token, slug, baseSha);
        List<CreateTreeEntry> entries = new ArrayList<>();
        // The blobs are independent of each other, so they are created concurrently on the blob pool.
        entries.addAll(readAll(filesOf(command).stream()
                .<Supplier<CreateTreeEntry>>map(file -> () -> createTreeEntry(token, slug, file)).toList()));
        deletedPathsOf(command).forEach(path -> entries.add(new CreateTreeEntry(path, FILE_MODE, BLOB_TYPE, null)));
        String newTree = post(CREATE_TREE_PATH, token, new CreateTreeRequest(baseTree, entries),
                TREE_TYPE_REFERENCE, slug.owner(), slug.name()).sha();
        CreateCommitRequest request = new CreateCommitRequest(command.message(), newTree, List.of(baseSha),
                new CommitAuthor(command.authorName(), command.authorEmail()),
                new CommitAuthor(APP_COMMITTER_NAME, APP_COMMITTER_EMAIL));
        String newCommit = post(CREATE_COMMIT_PATH, token, request, COMMIT_TYPE,
                slug.owner(), slug.name()).sha();
        return new PreparedCommit(newCommit, baseSha);
    }

    private CreateTreeEntry createTreeEntry(String token, RepositorySlug slug, WorkspaceFile file) {
        String blobSha = post(BLOBS_PATH, token, new CreateBlobRequest(encode(file.content()), BASE64_ENCODING),
                BLOB_TYPE_REFERENCE, slug.owner(), slug.name()).sha();
        // The created blob is a content address already known here: the readback of this commit and the next
        // validation find it in the caches instead of reading it back.
        if (blobSha != null && file.content() != null) {
            String key = slug.owner() + "/" + slug.name() + "@" + blobSha;
            blobCache.put(key, file.content());
            blobBytesCache.put(key, file.content().getBytes(StandardCharsets.UTF_8));
        }
        return new CreateTreeEntry(file.path(), FILE_MODE, BLOB_TYPE, blobSha);
    }

    private String headSha(String token, String owner, String repository, String ref) {
        GitHubReference reference = get(HEAD_REF_PATH, token, REFERENCE_TYPE, owner, repository, ref);
        if (reference == null || reference.object() == null || reference.object().sha() == null) {
            throw new ProviderClientException("The Git provider did not return the head of branch " + ref);
        }
        return reference.object().sha();
    }

    // Reads the head sha right after generating a repository, retrying while
    // the repository is not ready: generate answers before GitHub finishes
    // materializing the content, so an immediate read can race it. The race
    // surfaces as a 404 (the reference does not exist yet) or as a 409 (the
    // repository is still empty), so both are retried. The wait grows
    // exponentially up to a cap, so a repository that is ready after a few
    // hundred milliseconds is not held for a fixed second, and it stops once
    // the polling budget is spent. Setting one of the legacy fixed-interval
    // properties keeps the previous fixed-interval wait.
    private String awaitGeneratedHeadSha(String flow, String token, String owner, String repository, String ref) {
        return awaitHead(flow, owner, repository, () -> headSha(token, owner, repository, ref));
    }

    // Time to wait before the next poll, or zero when the wait is over.
    private long nextPause(int polls, long waited, long delay) {
        if (properties.isGenerateReadyFixedInterval()) {
            boolean exhausted = polls >= Math.max(1, properties.getGenerateReadyMaxAttempts());
            return exhausted ? 0L : Math.max(1L, properties.getGenerateReadyDelayMs());
        }
        long remaining = properties.getGenerateReadyBudgetMs() - waited;
        return remaining <= 0 ? 0L : Math.max(1L, Math.min(delay, remaining));
    }

    private void sleep(long millis) {
        try {
            clock.sleep(millis);
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new ProviderTransientException("The generate readiness wait was interrupted", interruption);
        }
    }

    // A commit sha is a content address: the tree it points to never changes.
    private String commitTreeSha(String token, RepositorySlug slug, String commitSha) {
        String key = slug.owner() + "/" + slug.name() + "@" + commitSha;
        Optional<String> cached = commitTreeCache.get(key);
        if (cached.isPresent()) {
            return cached.get();
        }
        GitHubCommit commit = get(COMMIT_PATH, token, COMMIT_TYPE, slug.owner(), slug.name(), commitSha);
        if (commit == null || commit.tree() == null || commit.tree().sha() == null) {
            throw new ProviderClientException("The Git provider did not return the tree of commit " + commitSha);
        }
        commitTreeCache.put(key, commit.tree().sha());
        return commit.tree().sha();
    }

    // A blob sha is a content address: the same sha always has the same content.
    private String readBlob(String token, RepositorySlug slug, String blobSha) {
        String key = slug.owner() + "/" + slug.name() + "@" + blobSha;
        Optional<String> cached = blobSha == null ? Optional.empty() : blobCache.get(key);
        if (cached.isPresent()) {
            return cached.get();
        }
        BlobContent blob = get(BLOB_PATH, token, BLOB_CONTENT_TYPE, slug.owner(), slug.name(), blobSha);
        if (blob == null || blob.content() == null) {
            return "";
        }
        String content = BASE64_ENCODING.equalsIgnoreCase(blob.encoding())
                ? new String(Base64.getMimeDecoder().decode(blob.content()), StandardCharsets.UTF_8)
                : blob.content();
        if (blobSha != null) {
            blobCache.put(key, content);
        }
        return content;
    }

    private boolean isEditorFile(TreeEntry entry, String editorRoot, boolean includeTestArtifacts) {
        boolean insideEditorRoot = entry != null && entry.path() != null
                && isInsideEditorRoot(entry.path(), editorRoot);
        boolean insideSandboxTestsWrapper = includeTestArtifacts && entry != null && entry.path() != null
                && normalize(entry.path()).startsWith("tests/");
        return entry != null
                && BLOB_TYPE.equals(entry.type())
                && entry.path() != null
                && (insideEditorRoot || insideSandboxTestsWrapper)
                && (includeTestArtifacts || !hasTestsFolder(entry.path()))
                && (includeTestArtifacts || !isHiddenTestPath(entry.path()));
    }

    private static boolean isHiddenTestPath(String path) {
        return normalize(path).contains("/src/test/java/ar/edu/utn/hidden/")
                || normalize(path).startsWith("src/test/java/ar/edu/utn/hidden/");
    }

    private static boolean isInsideEditorRoot(String path, String editorRoot) {
        String normalized = normalize(path);
        return editorRoot.isEmpty() || normalized.equals(editorRoot) || normalized.startsWith(editorRoot + "/");
    }

    private static boolean hasTestsFolder(String path) {
        for (String segment : normalize(path).split("/")) {
            if (TESTS_FOLDER.equalsIgnoreCase(segment)) {
                return true;
            }
        }
        return false;
    }

    private String editorRoot() {
        String configured = properties.getEditorRoot();
        return isPresent(configured) ? normalize(configured) : DEFAULT_EDITOR_ROOT;
    }

    private String organization(GitCourseConfig courseConfig) {
        if (courseConfig != null && isPresent(courseConfig.organizationOrGroup())) {
            return courseConfig.organizationOrGroup();
        }
        String configured = properties.getGithub().getOrganization();
        if (isPresent(configured)) {
            return configured;
        }
        throw new WorkspaceNotConfiguredException("The GitHub organization of the course is not configured");
    }

    private WorkspaceRepository toWorkspaceRepository(String flow, GitHubRepository repository, String owner,
            String name, String token) {
        String defaultBranch = defaultBranchOf(repository);
        return new WorkspaceRepository(repositoryId(repository, owner, name),
                repository.htmlUrl(), defaultBranch,
                phase(flow, PHASE_HEAD_WAIT, owner + "/" + name,
                        () -> awaitGeneratedHeadSha(flow, token, owner, name, defaultBranch)));
    }

    private <T> T phase(String flow, String phase, String subject, Supplier<T> action) {
        return timings.phase(flow, phase, subject, action);
    }

    private void phase(String flow, String phase, String subject, Runnable action) {
        timings.phase(flow, phase, subject, action);
    }

    private static String repositoryId(GitHubRepository repository, String owner, String name) {
        return isPresent(repository.fullName()) ? repository.fullName() : owner + "/" + name;
    }

    private static String defaultBranchOf(GitHubRepository repository) {
        return repository != null && isPresent(repository.defaultBranch())
                ? repository.defaultBranch()
                : DEFAULT_BRANCH;
    }

    private static CommitSummary toCommitSummary(HistoryCommit commit) {
        String authorName = null;
        Instant committedAt = null;
        if (commit.commit() != null && commit.commit().author() != null) {
            authorName = commit.commit().author().name();
            committedAt = parseInstant(commit.commit().author().date());
        }
        return new CommitSummary(commit.sha(), messageOf(commit), authorName, committedAt);
    }

    private static String messageOf(HistoryCommit commit) {
        return commit.commit() == null ? null : commit.commit().message();
    }

    private static Instant parseInstant(String value) {
        if (!isPresent(value)) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    private static int clampPageSize(int limit) {
        return Math.max(MIN_PAGE_SIZE, Math.min(MAX_PAGE_SIZE, limit));
    }

    private static List<WorkspaceFile> filesOf(CommitCommand command) {
        return command.files() == null ? List.of() : command.files();
    }

    private static List<String> deletedPathsOf(CommitCommand command) {
        return command.deletedPaths() == null ? List.of() : command.deletedPaths();
    }

    private static String encode(String content) {
        return Base64.getEncoder().encodeToString(
                (content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
    }

    private static String normalize(String path) {
        return path.replace('\\', '/').replaceAll("^/+", "").replaceAll("/+$", "");
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Repository payload returned by the GitHub API.
     * @param fullName the owner and name, used as the provider identifier
     * @param htmlUrl the http url of the repository
     * @param defaultBranch the default branch of the repository
     * @param privateRepository whether the repository is private
     * @param template whether the repository is marked as a template
     * @param description the repository description, which carries the exact ownership marker
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubRepository(
            @JsonProperty("full_name") String fullName,
            @JsonProperty("html_url") String htmlUrl,
            @JsonProperty("default_branch") String defaultBranch,
            @JsonProperty("private") Boolean privateRepository,
            @JsonProperty("is_template") Boolean template,
            @JsonProperty("description") String description) {
    }

    /**
     * Body of a repository creation in the organization: private, with an initial commit.
     * @param name the repository name
     * @param privateRepository whether the repository is private
     * @param autoInit whether GitHub creates an initial commit on {@code main}
     * @param description the repository description, which carries the exact ownership marker
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CreateOrganizationRepositoryRequest(String name, @JsonProperty("private") boolean privateRepository,
            @JsonProperty("auto_init") boolean autoInit, String description) {

        /**
         * Creates a request without a description, kept for the platform repository.
         * @param nameValue the repository name
         * @param privateRepositoryValue whether the repository is private
         * @param autoInitValue whether GitHub creates an initial commit
         */
        CreateOrganizationRepositoryRequest(String nameValue, boolean privateRepositoryValue, boolean autoInitValue) {
            this(nameValue, privateRepositoryValue, autoInitValue, null);
        }
    }

    /**
     * Body of a repository generation request.
     * @param owner the account that will own the generated repository
     * @param name the name of the generated repository
     * @param description the description of the generated repository
     * @param privateRepository whether the repository is private
     * @param includeAllBranches whether every template branch is copied
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)

    record GenerateRepositoryRequest(String owner, String name, String description,
            @JsonProperty("private") boolean privateRepository,
            @JsonProperty("include_all_branches") boolean includeAllBranches) {
    }

    /**
     * Body of a repository patch that marks it as a template.
     * @param template whether the repository is a template
     */
    record PatchRepositoryRequest(@JsonProperty("is_template") boolean template) {
    }

    /**
     * Branch payload returned by the paginated branches endpoint.
     * @param name short branch name
     * @param commit object the branch points to
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubBranch(String name, GitHubObject commit) {
    }

    /**
     * Git reference payload returned by the GitHub API.
     * @param ref the full reference name
     * @param object the object the reference points to
     */
    record GitHubReference(String ref, GitHubObject object) {
    }

    /**
     * Git object a reference points to.
     * @param sha the object sha
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubObject(String sha) {
    }

    /**
     * Body of a reference update request.
     * @param sha the new head sha
     * @param force whether the update may not be a fast forward
     */
    record UpdateRefRequest(String sha, boolean force) {
    }

    record CreateReferenceRequest(String ref, String sha) {
    }

    /**
     * Body of a reference creation request.
     * @param ref the full name of the new reference, such as refs/heads/test
     * @param sha the commit the new reference points to
     */
    record CreateRefRequest(String ref, String sha) {
    }

    /**
     * Git commit payload returned by the GitHub API.
     * @param sha the commit sha
     * @param tree the tree the commit points to
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubCommit(String sha, GitHubTreeReference tree) {
    }

    /**
     * Tree a commit points to.
     * @param sha the tree sha
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubTreeReference(String sha) {
    }

    /**
     * Git blob payload returned by the GitHub API.
     * @param sha the blob sha
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubBlob(String sha) {
    }

    /**
     * Git tree payload returned by the GitHub API.
     * @param sha the tree sha
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubTree(String sha) {
    }

    /**
     * Listing of a git tree.
     * @param tree the entries of the tree
     * @param truncated whether GitHub cut the listing because it was too large
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record TreeListing(List<TreeEntry> tree, @JsonProperty("truncated") Boolean truncated) {
    }

    /**
     * Single entry of a git tree.
     * @param path the repository relative path
     * @param mode the git file mode
     * @param type the git object type
     * @param sha the object sha
     * @param size the blob size in bytes, absent for trees and submodules
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record TreeEntry(String path, String mode, String type, String sha, Long size) {
    }

    /**
     * One blob of the certified source snapshot, with its exact bytes kept
     * base64-encoded so the destination receives them unchanged.
     * @param path the repository relative path
     * @param mode the git file mode
     * @param contentBase64 the exact blob bytes as returned by the provider
     */
    private record SourceBlob(String path, String mode, String contentBase64) {
    }

    /**
     * Immutable snapshot and destination shared by the bootstrap and retry
     * attempts of one provisioning run.
     * @param destinationConfig the resolved cohort configuration
     * @param command the workspace command with the branch and ownership marker
     * @param templateCommitSha the certified immutable template commit
     * @param sourceTree the complete certified source tree
     * @param sourceTreeSha the certified source tree sha
     * @param repository the owned destination repository
     */
    private record SnapshotCopy(GitCourseConfig destinationConfig, CreateWorkspaceCommand command,
            String templateCommitSha, List<SourceBlob> sourceTree, String sourceTreeSha,
            GitHubRepository repository) {
    }

    /**
     * State shared by one walk of a certified template source tree.
     * @param baseUrl the provider API base URL
     * @param token the scoped read token
     * @param slug the source repository
     * @param blobs the collected blobs by repository relative path
     * @param visited the prefixed tree shas already walked
     */
    private record SourceTreeWalk(URI baseUrl, String token, RepositorySlug slug, Map<String, SourceBlob> blobs,
            Set<String> visited) {
    }

    /**
     * Compare response fields used by the submission diff.
     * @param files the changed files listed by the provider
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubCompare(List<GitHubCompareFile> files) {
    }

    /**
     * One changed file listed by the compare endpoint.
     * @param filename the repository relative path in the compared head
     * @param previousFilename the path before the rename, for renamed files
     * @param status the provider change status
     * @param additions the number of added lines
     * @param deletions the number of removed lines
     * @param patch the unified diff, absent for binary or too large files
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GitHubCompareFile(String filename, @JsonProperty("previous_filename") String previousFilename,
            String status, int additions, int deletions, String patch) {
    }

    /**
     * Body of a file creation request through the Contents API.
     * @param message the commit message
     * @param content the base64 encoded content
     * @param branch the branch that receives the first commit
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CreateFileRequest(String message, String content, String branch) {
    }

    /**
     * Response of a file written through the Contents API.
     * @param commit the commit that carries the file
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ContentsWriteResponse(ContentsCommit commit) {
    }

    /**
     * Commit returned after writing a file through the Contents API.
     * @param sha the commit sha
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record ContentsCommit(String sha) {
    }

    /**
     * Body of a blob creation request.
     * @param content the base64 encoded content
     * @param encoding the content encoding
     */
    record CreateBlobRequest(String content, String encoding) {
    }

    /**
     * Body of a tree creation request.
     * @param baseTree the tree the new tree is built on top of
     * @param tree the entries added to the repository
     */
    record CreateTreeRequest(@JsonProperty("base_tree") String baseTree, List<CreateTreeEntry> tree) {
    }

    /**
     * Single entry of a tree creation request.
     * @param path the repository relative path
     * @param mode the git file mode
     * @param type the git object type
     * @param sha the blob sha
     */
    record CreateTreeEntry(String path, String mode, String type, String sha) {
    }

    /**
     * Body of a commit creation request.
     * @param message the commit message
     * @param tree the tree of the commit
     * @param parents the parent commit shas
     * @param author the author of the commit
     * @param committer the committer of the commit
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record CreateCommitRequest(String message, String tree, List<String> parents,
            CommitAuthor author, CommitAuthor committer) {
    }

    /**
     * Identity of an author or a committer.
     * @param name the display name
     * @param email the email
     */
    record CommitAuthor(String name, String email) {
    }

    /**
     * Base64 content of a git blob returned by the GitHub API.
     * @param content the encoded content
     * @param encoding the content encoding
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record BlobContent(String content, String encoding) {
    }

    /**
     * Commit of the history listing returned by the GitHub API.
     * @param sha the commit sha
     * @param commit the details of the commit
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record HistoryCommit(String sha, HistoryCommitDetails commit) {
    }

    /**
     * Details of a commit of the history listing.
     * @param message the commit message
     * @param author the author of the commit
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record HistoryCommitDetails(String message, HistoryAuthor author) {
    }

    /**
     * Author of a commit of the history listing.
     * @param name the display name
     * @param email the email
     * @param date the ISO instant at which the commit was authored
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record HistoryAuthor(String name, String email, String date) {
    }
}
