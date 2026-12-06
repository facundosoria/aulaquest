package ar.edu.utn.frc.tup.p4.workspace.validation.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

/**
 * Repository of the stored template validation reports.
 */
public interface ChallengeTemplateValidationJpaRepository
        extends JpaRepository<ChallengeTemplateValidationEntity, UUID> {

    /**
     * Finds the report of an exact pair of commits for a version of the rule set.
     * @param challengeId the challenge
     * @param mainSha the main commit
     * @param testsSha the tests commit, empty when the branch does not exist
     * @param validatorVersion the version of the rule set
     * @return the stored report, if any
     */
    Optional<ChallengeTemplateValidationEntity> findByChallengeIdAndMainShaAndTestsShaAndValidatorVersion(
            String challengeId, String mainSha, String testsSha, String validatorVersion);

    /**
     * Finds the most recent report of a challenge.
     * @param challengeId the challenge
     * @return the latest stored report, if any
     */
    Optional<ChallengeTemplateValidationEntity> findFirstByChallengeIdOrderByCreatedAtDesc(String challengeId);
}
