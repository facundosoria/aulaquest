package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackDraftEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Private drafts scoped to both feedback and authorized reviewer identity. */
public interface LlmGradingFeedbackDraftJpaRepository extends JpaRepository<LlmGradingFeedbackDraftEntity, UUID> {
    /**
     * Reads only the working copy of the caller.
     * @param feedbackId stable feedback identity
     * @param reviewerId authenticated reviewer
     * @return that reviewer's private draft, empty when none exists
     */
    Optional<LlmGradingFeedbackDraftEntity> findByFeedbackIdAndReviewerId(UUID feedbackId, String reviewerId);
    /**
     * Retention stays protected while any teacher still has a private working copy.
     * @param feedbackId stable feedback identity
     * @return whether any private draft exists
     */
    boolean existsByFeedbackId(UUID feedbackId);
}
