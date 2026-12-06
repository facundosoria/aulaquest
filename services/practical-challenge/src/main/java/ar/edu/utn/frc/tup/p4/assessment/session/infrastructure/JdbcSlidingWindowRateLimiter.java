package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Sliding-window rate limiter kept in PostgreSQL ({@code assessment_rate_limit_hits}, V51), so
 * every replica of the service counts the same requests of a key (S3-HU16). It keeps the rules of
 * {@link SlidingWindowRateLimiter}: every accepted request counts, a refused one does not, and the
 * wait it advises ends when the oldest request of the window leaves it.
 *
 * <p>Each count runs in a transaction of its own that first takes a transaction-level advisory lock
 * on the bucket and key, so two replicas counting the same key at once are serialized and cannot
 * both slip under the limit. The count commits whatever the caller does next: a request that fails
 * later still counts, which is what slows a brute force down.
 */
@SuppressWarnings("PMD.CommentSize")
public class JdbcSlidingWindowRateLimiter implements SlidingWindowCounter {

    /** Longest key stored, the width of {@code rate_key}; a longer one is cut. */
    static final int MAX_KEY_LENGTH = 64;

    /** Serializes the counts of one bucket and key across replicas, until the transaction ends. */
    private static final String LOCK = "SELECT pg_advisory_xact_lock(hashtextextended(?, 0))";

    /** Forgets the requests of a key that left the window. */
    private static final String DELETE_OLD_OF_KEY = "DELETE FROM assessment_rate_limit_hits "
            + "WHERE bucket = ? AND rate_key = ? AND hit_at <= ?";

    /** Requests of a key still inside the window, and the oldest of them. */
    private static final String COUNT = "SELECT count(*) AS hits, min(hit_at) AS oldest "
            + "FROM assessment_rate_limit_hits WHERE bucket = ? AND rate_key = ?";

    /** Counts an accepted request. */
    private static final String INSERT = "INSERT INTO assessment_rate_limit_hits (bucket, rate_key, hit_at) "
            + "VALUES (?, ?, ?)";

    /** Gives back the most recent request of a key. */
    private static final String DELETE_NEWEST_OF_KEY = "DELETE FROM assessment_rate_limit_hits WHERE hit_id = "
            + "(SELECT max(hit_id) FROM assessment_rate_limit_hits WHERE bucket = ? AND rate_key = ?)";

    /** Forgets every request of the bucket that left the window. */
    private static final String DELETE_OLD = "DELETE FROM assessment_rate_limit_hits WHERE bucket = ? AND hit_at <= ?";

    /** Keys of the bucket with a request still stored. */
    private static final String TRACKED = "SELECT count(DISTINCT rate_key) FROM assessment_rate_limit_hits "
            + "WHERE bucket = ?";

    /** Which limit the rows belong to, so several limits share the table. */
    private final String bucket;

    /** Requests one key may make inside the window. */
    private final int maxRequests;

    /** Length of the window. */
    private final Duration window;

    /** Access to the shared table. */
    private final JdbcTemplate jdbcTemplate;

    /** A transaction of its own per count, committed whatever the caller does next. */
    private final TransactionTemplate transactions;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the limiter.
     * @param bucketName which limit the rows belong to, at most 32 characters
     * @param requestsPerWindow requests one key may make inside the window
     * @param windowLength length of the window
     * @param jdbc access to the shared table
     * @param transactionManager transactions of the application datasource
     * @param timeSource time source
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public JdbcSlidingWindowRateLimiter(String bucketName, int requestsPerWindow, Duration windowLength,
            JdbcTemplate jdbc, PlatformTransactionManager transactionManager, Clock timeSource) {
        this.bucket = bucketName;
        this.maxRequests = requestsPerWindow;
        this.window = windowLength;
        this.jdbcTemplate = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.clock = timeSource;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void acquire(String key) {
        String rateKey = boundedKey(key);
        Instant now = clock.instant();
        Long retryAfter = transactions.execute(status -> countOrRefuse(rateKey, now));
        if (retryAfter != null && retryAfter > 0) {
            throw new SourceRateLimitedException(retryAfter);
        }
    }

    /**
     * {@inheritDoc}
     * It takes the same advisory lock as a count, so a release and a count of the key never interleave.
     */
    @Override
    public void release(String key) {
        String rateKey = boundedKey(key);
        transactions.executeWithoutResult(status -> {
            jdbcTemplate.query(LOCK, row -> { }, bucket + ':' + rateKey);
            jdbcTemplate.update(DELETE_NEWEST_OF_KEY, bucket, rateKey);
        });
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public void evictIdle() {
        Timestamp windowStart = Timestamp.from(clock.instant().minus(window));
        transactions.executeWithoutResult(status -> jdbcTemplate.update(DELETE_OLD, bucket, windowStart));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public int trackedKeys() {
        Integer tracked = jdbcTemplate.queryForObject(TRACKED, Integer.class, bucket);
        return tracked == null ? 0 : tracked;
    }

    private long countOrRefuse(String rateKey, Instant now) {
        jdbcTemplate.query(LOCK, row -> { }, bucket + ':' + rateKey);
        jdbcTemplate.update(DELETE_OLD_OF_KEY, bucket, rateKey, Timestamp.from(now.minus(window)));
        WindowState state = jdbcTemplate.queryForObject(COUNT, (row, index) -> {
            Timestamp oldest = row.getTimestamp("oldest");
            return new WindowState(row.getLong("hits"), oldest == null ? null : oldest.toInstant());
        }, bucket, rateKey);
        if (state != null && state.hits() >= maxRequests && state.oldest() != null) {
            return SlidingWindowRateLimiter.secondsUntil(state.oldest().plus(window), now);
        }
        jdbcTemplate.update(INSERT, bucket, rateKey, Timestamp.from(now));
        return 0;
    }

    private static String boundedKey(String key) {
        String value = key == null ? "" : key;
        return value.length() > MAX_KEY_LENGTH ? value.substring(0, MAX_KEY_LENGTH) : value;
    }

    /**
     * The requests of a key inside the window.
     * @param hits how many there are
     * @param oldest when the oldest was made, or {@code null} when there is none
     */
    private record WindowState(long hits, Instant oldest) {
    }
}
