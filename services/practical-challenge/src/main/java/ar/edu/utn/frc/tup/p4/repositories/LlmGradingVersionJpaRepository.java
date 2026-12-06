package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/** Persistence of immutable challenge-owned LLM grading versions. */
@SuppressWarnings("PMD.CommentSize")
public interface LlmGradingVersionJpaRepository extends JpaRepository<LlmGradingVersionEntity, UUID> {

    /**
     * Reuses exact immutable prompt content only within the same challenge.
     * @param challengeId shared owner
     * @param template platform prompt version
     * @param content exact serialized rubric
     * @return compatible original identity, preserving its acknowledgement
     */
    Optional<LlmGradingVersionEntity> findFirstByPracticalChallengeIdAndPromptTemplateVersionAndRubricContentOrderByVersionDesc(
            String challengeId, String template, String content);

    /**
     * Resolves an exact immutable reference only within its owning challenge.
     * @param id saved projection identity
     * @param challengeId owning challenge
     * @return matching version without consulting the legacy selection
     */
    Optional<LlmGradingVersionEntity> findByIdAndPracticalChallengeId(UUID id, String challengeId);

    /**
     * Reads the most recent allocation while the caller holds the owning challenge's write lock.
     * @param challengeId owning challenge
     * @return latest version, if authoring has configured a rubric
     */
    Optional<LlmGradingVersionEntity> findFirstByPracticalChallengeIdOrderByVersionDesc(String challengeId);
}
