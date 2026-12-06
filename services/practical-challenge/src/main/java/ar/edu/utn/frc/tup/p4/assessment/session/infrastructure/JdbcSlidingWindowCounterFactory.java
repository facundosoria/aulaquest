package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.Duration;

/**
 * Creates counters kept in PostgreSQL and shared by every replica (S3-HU16), used where the shared
 * state is on ({@link SharedSessionState}).
 */
@Component
@ConditionalOnExpression(SharedSessionState.ENABLED)
@SuppressWarnings("PMD.CommentSize")
public class JdbcSlidingWindowCounterFactory implements SlidingWindowCounterFactory {

    /** Access to the shared table. */
    private final JdbcTemplate jdbcTemplate;

    /** Transactions of the application datasource. */
    private final PlatformTransactionManager transactionManager;

    /** Time source of the counters. */
    private final Clock clock;

    /**
     * Creates the factory.
     * @param jdbc access to the shared table
     * @param transactions transactions of the application datasource
     * @param timeSource time source of the counters
     */
    public JdbcSlidingWindowCounterFactory(JdbcTemplate jdbc, PlatformTransactionManager transactions,
            Clock timeSource) {
        this.jdbcTemplate = jdbc;
        this.transactionManager = transactions;
        this.clock = timeSource;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public SlidingWindowCounter create(String bucket, int maxRequests, Duration window) {
        return new JdbcSlidingWindowRateLimiter(bucket, maxRequests, window, jdbcTemplate, transactionManager,
                clock);
    }
}
