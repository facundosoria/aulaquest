package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Stable feedback; all writes serialize on the owning attempt before reading this repository. */
@SuppressWarnings("PMD.CommentSize")
public interface LlmGradingFeedbackJpaRepository extends JpaRepository<LlmGradingFeedbackEntity, UUID> {
    /**
     * Reads the one logical feedback of an attempt, never its private drafts.
     * @param attemptId owning attempt
     * @return effective publication, empty when none exists
     */
    Optional<LlmGradingFeedbackEntity> findByAttemptId(String attemptId);

    /**
     * Counts published corrections of one rubric version, used to calibrate the reviewer.
     * @param rubricVersionId pinned rubric version
     * @return number of published corrections for that version
     */
    @org.springframework.data.jpa.repository.Query(value = "select count(*) from llm_grading_feedback f "
            + "join attempts a on a.attempt_id = f.attempt_id where a.llm_grading_version_id = :rubricVersionId",
            nativeQuery = true)
    long countPublishedForRubric(@org.springframework.data.repository.query.Param("rubricVersionId") UUID rubricVersionId);
}
