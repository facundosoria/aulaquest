package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Runs a refresh query in a read-only transaction timed out at
 * {@code market.observability.query-timeout}. A JPA query hint is a
 * compile-time constant and cannot read a property; a transaction timeout
 * makes Hibernate apply the remaining time to every statement, so a slow
 * database cannot hold the refresher (and its shared scheduler thread)
 * longer than the configured value.
 */
@Component
public class ObservabilityQueryRunner {

    /**
     * Transaction manager of the application database.
     */
    private final PlatformTransactionManager transactionManager;

    /**
     * Holder of the query timeout, read on every call.
     */
    private final ObservabilityProperties properties;

    /**
     * Creates the runner.
     *
     * @param manager transaction manager of the application database
     * @param observabilityProperties holder of the query timeout
     */
    public ObservabilityQueryRunner(PlatformTransactionManager manager,
            ObservabilityProperties observabilityProperties) {
        this.transactionManager = manager;
        this.properties = observabilityProperties;
    }

    /**
     * Runs the queries of one refresh in a timed, read-only transaction.
     *
     * @param queries the queries to run
     * @param <T> the type of their result
     * @return what the queries returned
     */
    public <T> T call(Supplier<T> queries) {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setReadOnly(true);
        Duration timeout = properties.getQueryTimeout();
        long wholeSeconds = timeout.toSeconds() + (timeout.toNanosPart() > 0 ? 1 : 0);
        template.setTimeout((int) Math.max(1L, wholeSeconds));
        return template.execute(status -> queries.get());
    }
}
