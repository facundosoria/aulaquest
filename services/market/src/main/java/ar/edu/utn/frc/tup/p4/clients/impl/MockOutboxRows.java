package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

/**
 * Outbox bookkeeping shared by the mock-transport publishers: once a mock
 * delivery ran, its outbox row is marked processed, as the relay would do.
 */
final class MockOutboxRows {

    private MockOutboxRows() {
    }

    /**
     * Marks the outbox row processed in its own short transaction; a row that
     * no longer exists is ignored.
     *
     * @param transactionTemplate short-transaction boundary
     * @param outboxEventRepository repository holding the row
     * @param rowId identifier of the outbox row just delivered
     */
    static void markProcessed(TransactionTemplate transactionTemplate, OutboxEventRepository outboxEventRepository,
                              UUID rowId) {
        transactionTemplate.executeWithoutResult(status ->
                outboxEventRepository.findById(rowId).ifPresent(row -> {
                    row.setProcessed(true);
                    row.setProcessedAt(Instant.now());
                    outboxEventRepository.save(row);
                }));
    }
}
