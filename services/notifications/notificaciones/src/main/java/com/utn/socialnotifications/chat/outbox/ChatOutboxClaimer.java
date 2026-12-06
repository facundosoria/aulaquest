package com.utn.socialnotifications.chat.outbox;

import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Claims due chat outbox rows with a lease so concurrent replicas never publish the same row.
 *
 * <p>The claim is one short transaction: it locks the due rows with {@code FOR UPDATE SKIP LOCKED}
 * and pushes their next attempt forward by the lease. Another replica skips what this one holds, and
 * once the claim commits the lease keeps those rows out of everyone's reach until it expires, so a
 * replica that crashes mid-publish does not strand its rows.</p>
 *
 * <p>Deliberately not {@code final}: Spring applies {@code @Transactional} through a subclass proxy,
 * and a final class cannot be proxied.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChatOutboxClaimer {

    /** Outbox rows. */
    private final ChatOutboxEventRepository repository;

    /** Rows claimed per tick. */
    private final int batchSize;

    /** How long a claimed row stays invisible to the other replicas. */
    private final long leaseMs;

    /**
     * Creates the claimer.
     *
     * @param outboxRepository outbox rows.
     * @param size rows claimed per tick.
     * @param lease lease duration in milliseconds.
     */
    public ChatOutboxClaimer(final ChatOutboxEventRepository outboxRepository,
                             @Value("${app.chat.outbox.batch-size:50}") final int size,
                             @Value("${app.chat.outbox.lease-ms:30000}") final long lease) {
        this.repository = Objects.requireNonNull(outboxRepository, "outboxRepository must not be null");
        this.batchSize = Math.max(1, size);
        this.leaseMs = Math.max(1L, lease);
    }

    /**
     * Claims the rows due now and leases them for the configured duration, in one short transaction.
     *
     * @return the claimed rows, oldest first; empty when nothing is due.
     */
    @Transactional
    public List<ChatOutboxEvent> claimDue() {
        final Instant now = Instant.now();
        final List<ChatOutboxEvent> claimed = repository.claimPending(now, batchSize);
        final Instant leasedUntil = now.plusMillis(leaseMs);
        for (ChatOutboxEvent event : claimed) {
            event.renewLease(leasedUntil);
        }
        return claimed;
    }
}
