package com.utn.socialnotifications.notifications.outbox;

import com.utn.socialnotifications.notifications.model.OutboxEvent;
import com.utn.socialnotifications.notifications.repository.OutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Leases the outbox rows one replica may publish on this tick.
 *
 * <p>The claim runs in its own short transaction: the rows are locked while they are selected and
 * their lease is renewed before the commit, so after it no other replica sees them until the lease
 * runs out. Publishing happens outside this transaction, so a slow broker never holds a database
 * lock.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class OutboxClaimer {

    /** Outbox rows. */
    private final OutboxEventRepository repository;

    /** Most rows one tick may claim. */
    private final int batchSize;

    /** How long a claimed row stays out of reach of other replicas. */
    private final long leaseMs;

    /**
     * Creates the claimer.
     *
     * @param outboxRepository outbox rows.
     * @param size most rows one tick may claim.
     * @param lease lease duration in milliseconds.
     */
    public OutboxClaimer(final OutboxEventRepository outboxRepository,
                         @Value("${app.outbox.batch-size:50}") final int size,
                         @Value("${app.outbox.lease-ms:30000}") final long lease) {
        this.repository = Objects.requireNonNull(outboxRepository, "outboxRepository must not be null");
        this.batchSize = Math.max(1, size);
        this.leaseMs = Math.max(1L, lease);
    }

    /**
     * Claims the rows due now and leases them.
     *
     * @return the rows this replica owns until their lease runs out, oldest first.
     */
    @Transactional
    public List<OutboxEvent> claimDue() {
        final Instant now = Instant.now();
        final List<OutboxEvent> claimed = repository.claimPending(now, batchSize);
        final Instant leasedUntil = now.plusMillis(leaseMs);
        for (OutboxEvent event : claimed) {
            event.renewLease(leasedUntil);
        }
        return claimed;
    }
}
