package ar.edu.utn.frc.tup.p4.assessment.similarity.infrastructure;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;

/**
 * Settings of the similarity job.
 *
 * @param enabled whether frozen attempts are registered and compared
 * @param kgram tokens per k-gram
 * @param window k-grams per winnowing window
 * @param minTokens fewest tokens, after the starter is removed, a submission needs to be compared
 * @param minMatchTokens fewest tokens a shared stretch needs to count towards the score
 * @param commonMinClass fewest students a cohort needs before any fingerprint can be common to it
 * @param commonMinStudents fewest students that may share a fingerprint before it can be common to the class
 * @param commonShare fraction of the class above which a shared fingerprint is common and ignored
 * @param minScore lowest score that is stored as a pair
 * @param maxFragments most matched fragments stored per pair
 * @param snippetMaxChars longest snippet stored per side of a fragment
 * @param batchSize jobs a worker takes per run
 * @param claimTimeout how long a taken job may stay unfinished before it goes back to the queue
 * @param maxTries tries before a job is declared failed
 * @param retryDelay wait before a failed job is tried again
 */
@ConfigurationProperties(prefix = "app.assessment.similarity")
@SuppressWarnings("PMD.CommentSize")
public record SimilarityProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("12") int kgram,
        @DefaultValue("8") int window,
        @DefaultValue("48") int minTokens,
        @DefaultValue("30") int minMatchTokens,
        @DefaultValue("10") int commonMinClass,
        @DefaultValue("4") int commonMinStudents,
        @DefaultValue("0.50") double commonShare,
        @DefaultValue("0.20") double minScore,
        @DefaultValue("20") int maxFragments,
        @DefaultValue("1500") int snippetMaxChars,
        @DefaultValue("3") int batchSize,
        @DefaultValue("PT10M") Duration claimTimeout,
        @DefaultValue("5") int maxTries,
        @DefaultValue("PT1M") Duration retryDelay) {

    /** Name of the algorithm; the version adds a digest of the settings that decide fingerprints and pairs. */
    public static final String ALGORITHM = "winnow-v2";

    /** Smallest accepted count. */
    private static final int FLOOR = 1;

    /** Hexadecimal characters of the settings digest kept in the version. */
    private static final int DIGEST_CHARS = 8;

    /** Validates the settings at startup. */
    public SimilarityProperties {
        if (kgram < FLOOR || window < FLOOR || minTokens < FLOOR || minMatchTokens < FLOOR || commonMinClass < FLOOR
                || commonMinStudents < FLOOR || maxFragments < FLOOR || snippetMaxChars < FLOOR || batchSize < FLOOR
                || maxTries < FLOOR) {
            throw new IllegalArgumentException("app.assessment.similarity counts must be positive");
        }
        if (minScore <= 0 || minScore > 1) {
            throw new IllegalArgumentException("app.assessment.similarity.min-score must be within (0, 1]");
        }
        if (commonShare <= 0 || commonShare > 1) {
            throw new IllegalArgumentException("app.assessment.similarity.common-share must be within (0, 1]");
        }
        if (claimTimeout == null || claimTimeout.isNegative() || claimTimeout.isZero() || retryDelay == null
                || retryDelay.isNegative()) {
            throw new IllegalArgumentException("app.assessment.similarity durations must be valid");
        }
    }

    /**
     * The version stored with every fingerprint set and pair: the algorithm name and a digest of every setting that
     * changes a fingerprint or a pair. Changing any of them changes the version, so stored fingerprints built with
     * other settings are never compared with new ones, the reads hide the old pairs and the worker compares every
     * frozen attempt again.
     * @return for example {@code winnow-v2-1a2b3c4d}, at most 32 characters
     */
    public String algorithmVersion() {
        String settings = String.format(Locale.ROOT, "k=%d;w=%d;min=%d;match=%d;class=%d;students=%d;share=%s;score=%s",
                kgram, window, minTokens, minMatchTokens, commonMinClass, commonMinStudents, commonShare, minScore);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(settings.getBytes(StandardCharsets.UTF_8));
            return ALGORITHM + "-" + HexFormat.of().formatHex(digest).substring(0, DIGEST_CHARS);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is always available", impossible);
        }
    }
}
