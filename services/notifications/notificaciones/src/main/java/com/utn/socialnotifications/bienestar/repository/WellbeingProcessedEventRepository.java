package com.utn.socialnotifications.bienestar.repository;

import com.utn.socialnotifications.bienestar.model.WellbeingProcessedEvent;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for the idempotency rows of the wellbeing consumers.
 */
@SuppressWarnings("PMD.CommentSize")
public interface WellbeingProcessedEventRepository
        extends JpaRepository<WellbeingProcessedEvent, UUID> {

    /**
     * Deletes the idempotency rows older than a moment. Only technical bookkeeping is removed.
     *
     * @param cutoff first moment kept.
     * @return number of deleted rows.
     */
    long deleteByProcessedAtBefore(Instant cutoff);
}
