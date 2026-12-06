package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.EvaluatorDeployLock;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * {@link EvaluatorDeployLock} over a PostgreSQL transaction-level advisory
 * lock: every replica shares the database, so the lock holds across
 * instances. A deploy that finds the lock taken fails at once instead of
 * holding a connection while it waits. The lock lives in its own
 * transaction, so it is released when the deploy ends, even on failure or
 * when the caller runs inside another transaction.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.integration.t07.enabled", havingValue = "true")
public class PostgresEvaluatorDeployLock implements EvaluatorDeployLock {

    /** Fixed advisory lock key of "deploy evaluator model" (Tema 12, T07). */
    static final long DEPLOY_LOCK_KEY = 12_007_001L;

    /** Message when another deploy holds the lock. */
    static final String DEPLOY_IN_PROGRESS_MESSAGE =
            "Another evaluator model deployment is in progress: try again in a moment";

    /** Takes the lock if it is free and answers whether it did, without waiting. */
    private static final String TRY_LOCK_SQL = "select pg_try_advisory_xact_lock(?)";

    /** Runs the lock statement. */
    private final JdbcTemplate jdbcTemplate;

    /** Opens the transaction that scopes the lock. */
    private final PlatformTransactionManager transactionManager;

    /**
     * {@inheritDoc}
     */
    @Override
    public <T> T runExclusively(Supplier<T> action) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction.execute(status -> {
            Boolean acquired = jdbcTemplate.queryForObject(TRY_LOCK_SQL, Boolean.class, DEPLOY_LOCK_KEY);
            if (!Boolean.TRUE.equals(acquired)) {
                throw new LlmModelException(HttpStatus.CONFLICT, DEPLOY_IN_PROGRESS_MESSAGE);
            }
            return action.get();
        });
    }
}
