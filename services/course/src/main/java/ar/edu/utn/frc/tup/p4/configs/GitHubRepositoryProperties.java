package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Name;
import org.springframework.util.StringUtils;

import java.time.Duration;

/**
 * @param apiBaseUrl GitHub REST API this service reads public repositories from
 * @param rawBaseUrl host of raw files, outside the API quota; blank uses GitHub's
 * @param token read-only token; blank still works, with GitHub's anonymous quota
 * @param timeout connect and read timeout of each call to GitHub
 * @param maxTreeEntries most files and folders saved per repository
 * @param maxFileBytes largest file shown in the page; larger ones open on GitHub
 * @param refreshCooldown least time between two refreshes of a content; 0 = none
 */
// One @param per component, as a record needs; no room left for a summary.
@ConfigurationProperties(prefix = "app.git.github-repository")
@SuppressWarnings("PMD.CommentSize")
public record GitHubRepositoryProperties(@Name("api-base-url") String apiBaseUrl,
                                         @Name("raw-base-url") String rawBaseUrl,
                                         String token,
                                         Duration timeout,
                                         @Name("max-tree-entries") Integer maxTreeEntries,
                                         @Name("max-file-bytes") Long maxFileBytes,
                                         @Name("refresh-cooldown") Duration refreshCooldown) {

    /** Host of raw files when none is configured. */
    public static final String DEFAULT_RAW_BASE_URL = "https://raw.githubusercontent.com";

    /** Timeout when none is configured; GitHub is only called when publishing. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(3);

    /** Entries kept when no limit is configured. */
    public static final int DEFAULT_MAX_TREE_ENTRIES = 5000;

    /** Largest file shown when no limit is configured: 1 MB. */
    public static final long DEFAULT_MAX_FILE_BYTES = 1024L * 1024;

    /** Cooldown when none is configured; each refresh costs three API calls. */
    public static final Duration DEFAULT_REFRESH_COOLDOWN = Duration.ofMinutes(1);

    /** Start of an http or https address. */
    private static final String HTTP_SCHEME = "http";

    /** Prefix of every property, to name the one that failed. */
    private static final String PREFIX = "app.git.github-repository.";

    /**
     * Fills the defaults and fails the startup, naming the property, on a bad value.
     */
    public GitHubRepositoryProperties {
        if (!StringUtils.hasText(apiBaseUrl)) {
            throw new IllegalArgumentException(PREFIX + "api-base-url must not be blank");
        }
        rawBaseUrl = StringUtils.hasText(rawBaseUrl) ? rawBaseUrl : DEFAULT_RAW_BASE_URL;
        if (!rawBaseUrl.startsWith(HTTP_SCHEME)) {
            throw new IllegalArgumentException(PREFIX + "raw-base-url must be an http address");
        }
        timeout = timeout == null ? DEFAULT_TIMEOUT : timeout;
        maxTreeEntries = maxTreeEntries == null ? DEFAULT_MAX_TREE_ENTRIES : maxTreeEntries;
        maxFileBytes = maxFileBytes == null ? DEFAULT_MAX_FILE_BYTES : maxFileBytes;
        refreshCooldown = refreshCooldown == null ? DEFAULT_REFRESH_COOLDOWN : refreshCooldown;
        requirePositive(timeout.isNegative() || timeout.isZero(), "timeout");
        requirePositive(maxTreeEntries <= 0, "max-tree-entries");
        requirePositive(maxFileBytes <= 0, "max-file-bytes");
        if (refreshCooldown.isNegative()) {
            throw new IllegalArgumentException(PREFIX + "refresh-cooldown must not be negative");
        }
    }

    /**
     * @return {@code true} when calls carry a token, with GitHub's higher quota
     */
    public boolean authenticated() {
        return StringUtils.hasText(token);
    }

    @Override
    public String toString() {
        // The token must never reach a log through this record.
        return "GitHubRepositoryProperties[apiBaseUrl=" + apiBaseUrl + ", rawBaseUrl=" + rawBaseUrl
                + ", token=" + (authenticated() ? "***" : "") + ", timeout=" + timeout
                + ", maxTreeEntries=" + maxTreeEntries + ", maxFileBytes=" + maxFileBytes + ", refreshCooldown=" + refreshCooldown + "]";
    }

    private static void requirePositive(boolean invalid, String property) {
        if (invalid) {
            throw new IllegalArgumentException(PREFIX + property + " must be positive");
        }
    }
}
