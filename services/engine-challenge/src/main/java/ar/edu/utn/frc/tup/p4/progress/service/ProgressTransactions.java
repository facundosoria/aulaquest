package ar.edu.utn.frc.tup.p4.progress.service;

import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

/** Owns the read and write transaction policies used by the progress queries. */
@Component
public class ProgressTransactions {
    /** Read-only transaction used to load a view before any remote retry-ceiling read. */
    private final TransactionTemplate readOnly;
    /** Read-write transaction used to refresh projections. */
    private final TransactionTemplate readWrite;

    /**
     * Creates the two transaction policies.
     *
     * @param transactionManager transaction manager of the application
     */
    public ProgressTransactions(PlatformTransactionManager transactionManager) {
        this.readOnly = new TransactionTemplate(transactionManager);
        this.readOnly.setReadOnly(true);
        this.readWrite = new TransactionTemplate(transactionManager);
    }

    /**
     * Runs one read-only unit of work.
     *
     * @param callback work to run inside the transaction
     * @param <T> result type
     * @return the callback result
     */
    public <T> T read(TransactionCallback<T> callback) {
        return readOnly.execute(callback);
    }

    /**
     * Runs one read-write unit of work.
     *
     * @param callback work to run inside the transaction
     * @param <T> result type
     * @return the callback result
     */
    public <T> T write(TransactionCallback<T> callback) {
        return readWrite.execute(callback);
    }
}
