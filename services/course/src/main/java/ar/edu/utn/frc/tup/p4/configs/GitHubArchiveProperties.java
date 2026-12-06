package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.Name;

import java.time.Duration;

/**
 * @param maxBytes most bytes downloaded, and kept, per private repository
 * @param timeout connect and read timeout of the download
 * @param uploads files sent to the storage at the same time
 */
// How a private repository is downloaded once, with the teacher's token.
@ConfigurationProperties(prefix = "app.git.github-repository.archive")
public record GitHubArchiveProperties(@Name("max-bytes") Long maxBytes,
                                      Duration timeout,
                                      Integer uploads) {

    /** Largest repository when no limit is configured: 25 MB. */
    public static final long DEFAULT_MAX_BYTES = 25L * 1024 * 1024;

    /** Timeout when none is configured; GitHub builds the archive before sending it. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(15);

    /** Parallel uploads when none are configured. */
    public static final int DEFAULT_UPLOADS = 8;

    /** Prefix of every property, to name the one that failed. */
    private static final String PREFIX = "app.git.github-repository.archive.";

    /**
     * Fills the defaults and fails the startup, naming the property, on a bad value.
     */
    public GitHubArchiveProperties {
        maxBytes = maxBytes == null ? DEFAULT_MAX_BYTES : maxBytes;
        timeout = timeout == null ? DEFAULT_TIMEOUT : timeout;
        uploads = uploads == null ? DEFAULT_UPLOADS : uploads;
        requirePositive(maxBytes <= 0, "max-bytes");
        requirePositive(timeout.isNegative() || timeout.isZero(), "timeout");
        requirePositive(uploads <= 0, "uploads");
    }

    private static void requirePositive(boolean invalid, String property) {
        if (invalid) {
            throw new IllegalArgumentException(PREFIX + property + " must be positive");
        }
    }
}
