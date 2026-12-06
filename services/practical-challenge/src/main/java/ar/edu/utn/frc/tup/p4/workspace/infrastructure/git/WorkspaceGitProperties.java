package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import lombok.AccessLevel;
import lombok.Data;
import lombok.Setter;
import lombok.ToString;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties of the Git workspace module, bound from the
 * {@code app.git} prefix. It only carries references and non-sensitive
 * defaults: secret material such as the private key or the installation token
 * is resolved at runtime through the {@link SecretStore}.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app.git")
public class WorkspaceGitProperties {

    /** Default maximum number of historical submission files. */
    private static final int DEFAULT_SUBMISSION_MAX_FILES = 100;

    /** Default maximum UTF-8 bytes of a historical submission file. */
    private static final int DEFAULT_SUBMISSION_MAX_FILE_BYTES = 1_048_576;

    /** Default cumulative UTF-8 content budget for one historical review. */
    private static final int DEFAULT_SUBMISSION_MAX_TOTAL_BYTES = 4_194_304;

    /** Bounded historical review response, configured independently of editor writes. */
    private int submissionMaxFiles = DEFAULT_SUBMISSION_MAX_FILES;

    /** Maximum textual bytes of one historical review file. */
    private int submissionMaxFileBytes = DEFAULT_SUBMISSION_MAX_FILE_BYTES;

    /** Maximum cumulative textual bytes of a historical review response. */
    private int submissionMaxTotalBytes = DEFAULT_SUBMISSION_MAX_TOTAL_BYTES;

    /**
     * Default request timeout in milliseconds for a provider call.
     */
    private static final int DEFAULT_REQUEST_TIMEOUT_MS = 10000;

    /**
     * Default lifetime in milliseconds of the installation token cache.
     */
    private static final long DEFAULT_INSTALLATION_CACHE_MS = 600000L;

    /**
     * Default bounded wait, in milliseconds, for the attempt lock and for the
     * total retry waiting. A few seconds is enough for the short retries of the
     * module and keeps a slow provider from piling up waiting writers.
     */
    private static final long DEFAULT_LOCK_TIMEOUT_MS = 3000L;

    /**
     * Default number of attempts allowed while GitHub finishes materializing a
     * repository generated from a template.
     */
    private static final int DEFAULT_GENERATE_READY_MAX_ATTEMPTS = 5;

    /**
     * Default delay in milliseconds between head-read attempts while GitHub
     * finishes materializing a generated repository.
     */
    private static final long DEFAULT_GENERATE_READY_DELAY_MS = 800L;

    /** Default delay in milliseconds before the second head-read attempt. */
    private static final long DEFAULT_GENERATE_READY_INITIAL_DELAY_MS = 200L;

    /** Default growth factor of the delay between head-read attempts. */
    private static final double DEFAULT_GENERATE_READY_BACKOFF_FACTOR = 1.6D;

    /** Default cap in milliseconds of the delay between head-read attempts. */
    private static final long DEFAULT_GENERATE_READY_MAX_DELAY_MS = 1500L;

    /**
     * Default total polling budget in milliseconds. The previous fixed wait
     * slept 3.2 s in total, so this one is larger.
     */
    private static final long DEFAULT_GENERATE_READY_BUDGET_MS = 6000L;

    /** Default number of blobs read concurrently. */
    private static final int DEFAULT_BLOB_FETCH_CONCURRENCY = 6;

    /** Default number of cached immutable git objects. */
    private static final int DEFAULT_IMMUTABLE_CACHE_MAX_ENTRIES = 2000;

    /** Default cumulative characters of cached blob contents (about 32 MB). */
    private static final long DEFAULT_IMMUTABLE_CACHE_MAX_CHARS = 16_777_216L;

    /**
     * Provider used when a course does not pin one.
     */
    private String defaultProvider = "github";

    /**
     * Optional repository subtree that holds the editor template. Blank means
     * the repository root, which is the current Java Maven template layout.
     */
    private String editorRoot = "";

    /**
     * Secret store flavour selected at runtime (env, file or vault).
     */
    private String secretStore = "env";

    /**
     * Source of the per-course Git configuration (properties or courses).
     */
    private String courseSource = "properties";

    /**
     * Whether the professor Git pre-flight may run without a course id,
     * checking the configured workspace. It is the local setup verification
     * and only the dev profile enables it; outside it the pre-flight is
     * always course-scoped and an absent id is denied.
     */
    private boolean allowUnscopedPreflight;

    /**
     * Timeout in milliseconds for a single provider request.
     */
    private int requestTimeoutMs = DEFAULT_REQUEST_TIMEOUT_MS;

    /**
     * Number of retries after a retryable provider failure.
     */
    private int maxRetries = 2;

    /**
     * Bounded wait, in milliseconds, for the attempt lock and for the whole
     * retry waiting of a provider call. A lock that is not acquired in this
     * window fails as a conflict, and the retries never sleep past this budget.
     */
    private long lockTimeoutMs = DEFAULT_LOCK_TIMEOUT_MS;

    /**
     * Lifetime in milliseconds of the cached installation token.
     */
    private long installationCacheMs = DEFAULT_INSTALLATION_CACHE_MS;

    /**
     * Domain appended to the student id to build the commit author email.
     */
    private String commitAuthorEmailDomain = "students.local";

    /**
     * Number of attempts allowed while GitHub finishes materializing a
     * repository generated from a template before its default branch head can
     * be read. The generate call answers before the content is ready, so an
     * immediate read can race it. Legacy fixed-interval setting: it is only
     * used when it or {@link #generateReadyDelayMs} is set explicitly, and
     * otherwise replaced by the capped exponential polling below.
     */
    private int generateReadyMaxAttempts = DEFAULT_GENERATE_READY_MAX_ATTEMPTS;

    /**
     * Delay in milliseconds between head-read attempts while GitHub finishes
     * materializing a generated repository. Legacy fixed-interval setting, see
     * {@link #generateReadyMaxAttempts}.
     */
    private long generateReadyDelayMs = DEFAULT_GENERATE_READY_DELAY_MS;

    /**
     * Whether one of the two legacy fixed-interval properties was set, which
     * keeps the previous fixed-interval wait instead of the exponential one.
     */
    @Setter(AccessLevel.NONE)
    private boolean generateReadyFixedInterval;

    /**
     * Delay in milliseconds before the second head-read attempt of the
     * exponential wait that follows a repository generation.
     */
    private long generateReadyInitialDelayMs = DEFAULT_GENERATE_READY_INITIAL_DELAY_MS;

    /**
     * Factor that multiplies the delay after each unsuccessful head-read.
     */
    private double generateReadyBackoffFactor = DEFAULT_GENERATE_READY_BACKOFF_FACTOR;

    /**
     * Largest delay in milliseconds between two head-read attempts.
     */
    private long generateReadyMaxDelayMs = DEFAULT_GENERATE_READY_MAX_DELAY_MS;

    /**
     * Total time in milliseconds the exponential wait keeps polling before it
     * gives up and rethrows the last provider answer.
     */
    private long generateReadyBudgetMs = DEFAULT_GENERATE_READY_BUDGET_MS;

    /**
     * Number of blobs of a tree read concurrently. A value of one or less reads
     * them sequentially on the calling thread.
     */
    private int blobFetchConcurrency = DEFAULT_BLOB_FETCH_CONCURRENCY;

    /**
     * Maximum number of immutable git objects (blobs, commit trees and trees
     * of a frozen commit) kept in memory. Zero disables the cache.
     */
    private int immutableCacheMaxEntries = DEFAULT_IMMUTABLE_CACHE_MAX_ENTRIES;

    /**
     * Maximum cumulative characters of the cached blob contents.
     */
    private long immutableCacheMaxChars = DEFAULT_IMMUTABLE_CACHE_MAX_CHARS;

    /**
     * Whether the template marking runs while the head of a generated template
     * repository is awaited, instead of before it.
     */
    private boolean templatePatchParallel = true;

    /**
     * GitHub specific configuration block.
     */
    private GitHub github = new GitHub();

    /**
     * Sets the legacy number of head-read attempts, which also selects the
     * previous fixed-interval wait.
     * @param attempts the number of attempts
     */
    public void setGenerateReadyMaxAttempts(int attempts) {
        this.generateReadyMaxAttempts = attempts;
        this.generateReadyFixedInterval = true;
    }

    /**
     * Sets the legacy delay between head-read attempts, which also selects the
     * previous fixed-interval wait.
     * @param delayMs the delay in milliseconds
     */
    public void setGenerateReadyDelayMs(long delayMs) {
        this.generateReadyDelayMs = delayMs;
        this.generateReadyFixedInterval = true;
    }

    /**
     * GitHub specific configuration. It only holds references and
     * non-sensitive values; the private key is resolved from the secret store
     * and is excluded from the generated string form so it is never accidental
     * log material.
     */
    @Data
    public static class GitHub {

        /**
         * The GitHub App identifier.
         */
        private String appId;

        /**
         * Inline private key, used only as a local development override.
         */
        @ToString.Exclude
        private String privateKey;

        /**
         * Path of the mounted private key file.
         */
        private String privateKeyPath;

        /**
         * Secret store reference of the private key.
         */
        private String privateKeyRef;

        /**
         * The GitHub App installation identifier.
         */
        private String installationId;

        /**
         * Organization that owns the course repositories.
         */
        private String organization;

        /**
         * Base template repository used to generate challenge templates.
         */
        private String baseTemplateRepository;

        /**
         * Pinned commit of the global base template. It is carried as the
         * traceability of the global base version when a repository is
         * generated from the global base template instead of a challenge type
         * template.
         */
        private String baseTemplateCommitSha;

        /**
         * GitHub API base URL.
         */
        private String baseUrl = "https://api.github.com";

        /**
         * GitHub Smart HTTP base URL, used for exact compare-and-swap ref updates.
         */
        private String gitBaseUrl = "https://github.com";
    }
}
