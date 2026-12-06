package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the one-use teacher Git bootstraps.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public interface TeacherGitBootstrapJpaRepository extends JpaRepository<TeacherGitBootstrapEntity, UUID> {

    /**
     * Finds a bootstrap by the hash of its clear code.
     * @param bootstrapHash hex SHA-256 of the bootstrap
     * @return the bootstrap, or empty when no bootstrap has that hash
     */
    Optional<TeacherGitBootstrapEntity> findByBootstrapHash(String bootstrapHash);

    /**
     * Consumes a live, uncancelled bootstrap exactly once. The conditional
     * update is the atomic gate: a second exchange, an expired bootstrap, a
     * cancelled one or an unknown id updates no row.
     * @param id the bootstrap id
     * @param now current instant
     * @return 1 when this call consumed it, 0 otherwise
     */
    @Modifying
    @Query("update TeacherGitBootstrapEntity b set b.consumedAt = :now "
            + "where b.id = :id and b.consumedAt is null and b.cancelledAt is null and b.expiresAt > :now")
    int consume(@Param("id") UUID id, @Param("now") Instant now);

    /**
     * Cancels every pending bootstrap of the exact challenge and group binding.
     * @param ownerUserId the professor id
     * @param challengeId the challenge id
     * @param groupId the group binding, or {@code null} for ungrouped
     * @param now the cancellation instant
     * @return the number of cancelled bootstraps
     */
    @Modifying
    @Query("update TeacherGitBootstrapEntity b set b.cancelledAt = :now "
            + "where b.ownerUserId = :ownerUserId and b.challengeId = :challengeId "
            + "and b.consumedAt is null and b.cancelledAt is null "
            + "and ((:groupId is null and b.groupId is null) or b.groupId = :groupId)")
    int cancelPending(@Param("ownerUserId") String ownerUserId, @Param("challengeId") String challengeId,
            @Param("groupId") UUID groupId, @Param("now") Instant now);

    /**
     * Cancels every pending bootstrap bound to a group.
     * @param ownerUserId the professor id
     * @param groupId the group id
     * @param now the cancellation instant
     * @return the number of cancelled bootstraps
     */
    @Modifying
    @Query("update TeacherGitBootstrapEntity b set b.cancelledAt = :now "
            + "where b.ownerUserId = :ownerUserId and b.groupId = :groupId "
            + "and b.consumedAt is null and b.cancelledAt is null")
    int cancelPendingOfGroup(@Param("ownerUserId") String ownerUserId, @Param("groupId") UUID groupId,
            @Param("now") Instant now);

    /**
     * Cancels every pending bootstrap of the caller in the authoritative organization.
     * @param ownerUserId the professor id
     * @param organizationId the trusted organization
     * @param now the cancellation instant
     * @return the number of cancelled bootstraps
     */
    @Modifying
    @Query("update TeacherGitBootstrapEntity b set b.cancelledAt = :now "
            + "where b.ownerUserId = :ownerUserId and b.consumedAt is null and b.cancelledAt is null "
            + "and b.id in (select b2.id from TeacherGitBootstrapEntity b2, PracticalChallengeEntity c "
            + "where b2.challengeId = c.id and c.organizationId = :organizationId "
            + "and b2.ownerUserId = :ownerUserId)")
    int cancelPendingOwned(@Param("ownerUserId") String ownerUserId, @Param("organizationId") UUID organizationId,
            @Param("now") Instant now);

    /**
     * Counts the live pending bootstraps of the caller in the organization.
     * @param ownerUserId the professor id
     * @param organizationId the trusted organization
     * @param now current instant
     * @return the number of live pending bootstraps
     */
    @Query("select count(b) from TeacherGitBootstrapEntity b, PracticalChallengeEntity c "
            + "where b.challengeId = c.id and c.organizationId = :organizationId "
            + "and b.ownerUserId = :ownerUserId and b.consumedAt is null and b.cancelledAt is null "
            + "and b.expiresAt > :now")
    long countPendingOwned(@Param("ownerUserId") String ownerUserId,
            @Param("organizationId") UUID organizationId, @Param("now") Instant now);

    /**
     * Counts the live pending bootstraps of a set of groups.
     * @param ownerUserId the professor id
     * @param organizationId the trusted organization
     * @param groupIds the groups to count
     * @param now current instant
     * @return one row per group with its pending bootstrap count
     */
    @Query("select b.groupId, count(b) from TeacherGitBootstrapEntity b, PracticalChallengeEntity c "
            + "where b.challengeId = c.id and c.organizationId = :organizationId "
            + "and b.ownerUserId = :ownerUserId and b.groupId in :groupIds "
            + "and b.consumedAt is null and b.cancelledAt is null and b.expiresAt > :now "
            + "group by b.groupId")
    List<Object[]> countPendingByGroup(@Param("ownerUserId") String ownerUserId,
            @Param("organizationId") UUID organizationId, @Param("groupIds") List<UUID> groupIds,
            @Param("now") Instant now);
}
