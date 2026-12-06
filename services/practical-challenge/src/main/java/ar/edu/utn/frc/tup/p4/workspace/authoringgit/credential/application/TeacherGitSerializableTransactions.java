package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Supplier;

/**
 * Runs a metadata or lifecycle mutation at SERIALIZABLE isolation with up to
 * three bounded retries of serialization or deadlock failures, before any
 * external effect. Exhaustion is answered with a safe 503, never a success.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class TeacherGitSerializableTransactions {

    /** Attempts, including the first one. */
    private static final int MAX_ATTEMPTS = 3;

    /** Transaction manager of the service. */
    private final PlatformTransactionManager manager;

    /**
     * Creates the helper.
     * @param transactionManager transaction manager of the service
     */
    public TeacherGitSerializableTransactions(PlatformTransactionManager transactionManager) {
        this.manager = transactionManager;
    }

    /**
     * Executes a mutation at SERIALIZABLE isolation.
     * @param work the mutation
     * @param <T> the result type
     * @return the result of the successful attempt
     * @throws TeacherGitSerializationUnavailableException when every attempt lost to concurrency
     */
    public <T> T execute(Supplier<T> work) {
        TransactionTemplate template = new TransactionTemplate(manager);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
        ConcurrencyFailureException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return template.execute(status -> work.get());
            } catch (ConcurrencyFailureException concurrency) {
                last = concurrency;
            }
        }
        TeacherGitSerializationUnavailableException unavailable =
                new TeacherGitSerializationUnavailableException();
        if (last != null) {
            unavailable.initCause(last);
        }
        throw unavailable;
    }
}
