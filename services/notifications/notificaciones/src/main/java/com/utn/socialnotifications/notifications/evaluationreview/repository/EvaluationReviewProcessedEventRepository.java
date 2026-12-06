package com.utn.socialnotifications.notifications.evaluationreview.repository;

import com.utn.socialnotifications.notifications.evaluationreview.model.EvaluationReviewProcessedEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Filas de idempotencia del listener de avisos agrupados de notas en revisión.
 */
@Repository
public interface EvaluationReviewProcessedEventRepository
        extends JpaRepository<EvaluationReviewProcessedEvent, UUID> {
}
