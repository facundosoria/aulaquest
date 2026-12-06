package ar.edu.utn.frc.tup.p4.assessment.stacklayer.infrastructure;

import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * Build state of the challenge toolchain layers.
 */
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeStackLayerJpaRepository extends JpaRepository<ChallengeStackLayerEntity, String> {

    /**
     * Challenges whose template commit has no published layers and no build in progress: provisioned,
     * with a commit, and either never built, built for another commit, not held by a live lease, and not
     * failed too many times on the same commit.
     * @param ready the provisioning status of a challenge whose template exists
     * @param building the state of a build in progress
     * @param failed the state of a failed build
     * @param now the current instant, to tell a live lease from an expired one
     * @param maxAttempts failed builds of one commit after which it is no longer offered
     * @param page how many challenges to return
     * @return the ids of the buildable challenges, oldest commit change first
     */
    @Query("select c.id from PracticalChallengeEntity c"
            + " where c.provisioningStatus = :ready and c.versionCommitSha is not null"
            + " and not exists (select l.challengeId from ChallengeStackLayerEntity l where l.challengeId = c.id and ("
            + " l.builtCommitSha = c.versionCommitSha"
            + " or (l.state = :building and l.leaseUntil > :now)"
            + " or (l.state = :failed and l.commitSha = c.versionCommitSha and l.attempts >= :maxAttempts)))"
            + " order by c.id")
    List<String> findBuildableChallengeIds(@Param("ready") ProvisioningStatus ready,
            @Param("building") ChallengeStackLayerState building, @Param("failed") ChallengeStackLayerState failed,
            @Param("now") Instant now, @Param("maxAttempts") int maxAttempts, Pageable page);
}
