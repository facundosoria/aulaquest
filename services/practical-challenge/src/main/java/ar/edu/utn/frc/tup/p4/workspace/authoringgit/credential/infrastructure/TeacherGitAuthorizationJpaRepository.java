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
 * Persistence of the teacher device authorizations.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize"})
public interface TeacherGitAuthorizationJpaRepository extends JpaRepository<TeacherGitAuthorizationEntity, UUID> {

    /**
     * Finds a credential by the hash of its bearer.
     * @param tokenHash hex SHA-256 of the bearer
     * @return the authorization, or empty when no credential has that hash
     */
    Optional<TeacherGitAuthorizationEntity> findByTokenHash(String tokenHash);

    /**
     * Lists the authorizations of one challenge and professor, newest first.
     * @param challengeId the challenge id
     * @param ownerUserId the professor id
     * @return the authorizations, with metadata only
     */
    List<TeacherGitAuthorizationEntity> findByChallengeIdAndOwnerUserIdOrderByCreatedAtDesc(String challengeId,
            String ownerUserId);

    /**
     * Finds one authorization of a challenge and professor.
     * @param id the authorization id
     * @param challengeId the challenge id
     * @param ownerUserId the professor id
     * @return the authorization, or empty when it does not belong to that pair
     */
    Optional<TeacherGitAuthorizationEntity> findByIdAndChallengeIdAndOwnerUserId(UUID id, String challengeId,
            String ownerUserId);

    /**
     * Finds one credential owned by the caller inside the authoritative organization.
     * @param id the authorization id
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the authorization, or empty when it belongs to another owner or organization
     */
    @Query(value = "select a.* from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where a.authorization_id = :id and c.organization_id = :organizationId "
            + " and a.owner_user_id = :ownerUserId", nativeQuery = true)
    Optional<TeacherGitAuthorizationEntity> findOwnedInOrganization(@Param("id") UUID id,
            @Param("organizationId") UUID organizationId, @Param("ownerUserId") String ownerUserId);

    /**
     * Lists the distinct challenges the caller owns credentials for inside the organization.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the distinct challenge ids
     */
    @Query(value = "select distinct a.challenge_id from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where c.organization_id = :organizationId and a.owner_user_id = :ownerUserId", nativeQuery = true)
    List<String> findOwnedChallengeIds(@Param("organizationId") UUID organizationId,
            @Param("ownerUserId") String ownerUserId);

    /**
     * Counts every credential of the caller in the organization.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the total count
     */
    @Query(value = "select count(*) from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where c.organization_id = :organizationId and a.owner_user_id = :ownerUserId", nativeQuery = true)
    long countOwned(@Param("organizationId") UUID organizationId, @Param("ownerUserId") String ownerUserId);

    /**
     * Counts the revoked credentials of the caller in the organization.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the revoked count
     */
    @Query(value = "select count(*) from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where c.organization_id = :organizationId and a.owner_user_id = :ownerUserId "
            + " and a.revoked_at is not null", nativeQuery = true)
    long countRevoked(@Param("organizationId") UUID organizationId, @Param("ownerUserId") String ownerUserId);

    /**
     * Counts the expired, not revoked credentials of the caller in the organization.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @param now current instant
     * @return the expired count
     */
    @Query(value = "select count(*) from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where c.organization_id = :organizationId and a.owner_user_id = :ownerUserId "
            + " and a.revoked_at is null and a.expires_at is not null and a.expires_at <= :now", nativeQuery = true)
    long countExpired(@Param("organizationId") UUID organizationId, @Param("ownerUserId") String ownerUserId,
            @Param("now") Instant now);

    /**
     * Counts the credentials of a set of groups by status.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @param groupIds the groups to count
     * @param now current instant
     * @return one row per group with total, active, expired and revoked counts
     */
    @Query(value = "select a.group_id, count(*), "
            + " coalesce(sum(case when a.revoked_at is null and (a.expires_at is null or a.expires_at > :now) "
            + "      then 1 else 0 end), 0), "
            + " coalesce(sum(case when a.revoked_at is null and a.expires_at is not null "
            + "      and a.expires_at <= :now then 1 else 0 end), 0), "
            + " coalesce(sum(case when a.revoked_at is not null then 1 else 0 end), 0) "
            + " from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where c.organization_id = :organizationId and a.owner_user_id = :ownerUserId "
            + " and a.group_id in (:groupIds) group by a.group_id", nativeQuery = true)
    List<Object[]> countByGroup(@Param("organizationId") UUID organizationId,
            @Param("ownerUserId") String ownerUserId, @Param("groupIds") List<UUID> groupIds,
            @Param("now") Instant now);

    /**
     * Counts the credentials of the caller in the organization that a selector would revoke.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @param ids explicit credential ids
     * @return the number of distinct owned ids among the selection
     */
    @Query(value = "select count(distinct a.authorization_id) from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where c.organization_id = :organizationId and a.owner_user_id = :ownerUserId "
            + " and a.authorization_id in (:ids)", nativeQuery = true)
    long countOwnedSelection(@Param("organizationId") UUID organizationId,
            @Param("ownerUserId") String ownerUserId, @Param("ids") List<UUID> ids);

    /**
     * Lists the still-active credentials of a group that a revocation would change.
     * @param groupId the group id
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the credential ids
     */
    @Query(value = "select a.authorization_id from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where a.group_id = :groupId and c.organization_id = :organizationId "
            + " and a.owner_user_id = :ownerUserId and a.revoked_at is null", nativeQuery = true)
    List<UUID> findRevocableGroupIds(@Param("groupId") UUID groupId, @Param("organizationId") UUID organizationId,
            @Param("ownerUserId") String ownerUserId);

    /**
     * Lists every still-active credential of the caller in the organization.
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the credential ids
     */
    @Query(value = "select a.authorization_id from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where c.organization_id = :organizationId and a.owner_user_id = :ownerUserId "
            + " and a.revoked_at is null", nativeQuery = true)
    List<UUID> findRevocableOwnedIds(@Param("organizationId") UUID organizationId,
            @Param("ownerUserId") String ownerUserId);

    /**
     * Lists the still-active credentials of an explicit owned selection.
     * @param ids explicit credential ids
     * @param organizationId the trusted organization
     * @param ownerUserId the professor id
     * @return the credential ids that would actually be revoked
     */
    @Query(value = "select a.authorization_id from teacher_git_authorization a "
            + " join practical_challenges c on c.practical_challenge_id = a.challenge_id "
            + " where a.authorization_id in (:ids) and c.organization_id = :organizationId "
            + " and a.owner_user_id = :ownerUserId and a.revoked_at is null", nativeQuery = true)
    List<UUID> findRevocableSelection(@Param("ids") List<UUID> ids, @Param("organizationId") UUID organizationId,
            @Param("ownerUserId") String ownerUserId);

    /**
     * Records that the credential was accepted, throttled so a busy Git client
     * does not write on every request.
     * @param id the authorization id
     * @param now current instant
     * @param since only a last use older than this instant is refreshed
     * @return the number of updated rows
     */
    @Modifying
    @Query("update TeacherGitAuthorizationEntity a set a.lastUsedAt = :now "
            + "where a.id = :id and (a.lastUsedAt is null or a.lastUsedAt < :since)")
    int touchLastUsed(@Param("id") UUID id, @Param("now") Instant now, @Param("since") Instant since);
}
