package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * JPA repository of {@link InlineGradingVersionEntity}.
 */
public interface InlineGradingVersionJpaRepository extends JpaRepository<InlineGradingVersionEntity, UUID> {

    /**
     * Finds the version of a challenge read at a main commit and a tests
     * commit: the key lives on the tests branch, so both identify the content.
     * @param practicalChallengeId the challenge id
     * @param templateCommitSha the main branch commit
     * @param testsCommitSha the tests branch commit
     * @return the version, if it was already created
     */
    Optional<InlineGradingVersionEntity> findByPracticalChallengeIdAndTemplateCommitShaAndTestsCommitSha(
            String practicalChallengeId, String templateCommitSha, String testsCommitSha);

    /**
     * Finds the version of a challenge read at a template commit, whatever
     * tests commit it used. Only for a snapshot whose tests commit is unknown.
     * @param practicalChallengeId the challenge id
     * @param templateCommitSha the main branch commit
     * @return the version, if it was already created
     */
    Optional<InlineGradingVersionEntity> findByPracticalChallengeIdAndTemplateCommitSha(
            String practicalChallengeId, String templateCommitSha);
}
