package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;

/**
 * JPA repository of {@link PracticalChallengeEntity}.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface PracticalChallengeJpaRepository extends JpaRepository<PracticalChallengeEntity, String> {

    /**
     * Checks a challenge's persisted organization before retrying local asynchronous work.
     * @param id the challenge identifier
     * @param organizationId the expected organization identifier
     * @return true when the challenge belongs to the expected organization
     */
    @Query("select case when count(c) > 0 then true else false end from PracticalChallengeEntity c "
            + "where c.id = :id and c.organizationId = :organizationId")
    boolean existsByIdAndOrganizationId(@Param("id") String id, @Param("organizationId") UUID organizationId);

    /**
     * Serializes private reference confirmations for one challenge.
     * @param id challenge identifier
     * @return locked challenge, if present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from PracticalChallengeEntity c where c.id = :id")
    Optional<PracticalChallengeEntity> findByIdForReferenceUpdate(@Param("id") String id);

    /**
     * Locks a challenge row so attempt repository ordinals are allocated
     * strictly one after another, without a cohort-wide lock.
     * @param id challenge identifier
     * @return the locked challenge, if present
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from PracticalChallengeEntity c where c.id = :id")
    Optional<PracticalChallengeEntity> findByIdForUpdate(@Param("id") String id);

    /**
     * Lists the variant rows a student can be drawn to for one Motor challenge id: the rows that
     * share the id (the base row included), in the same cohort and of the same challenge type, whose
     * template repository is ready. A row without a {@code challengeId} belongs to its own id.
     * @param motorChallengeId the Motor challenge id shared by the pool
     * @param courseCohortId the cohort of the pool base
     * @param challengeTypeId the challenge type row of the pool base
     * @param ready the status an eligible row must have
     * @param organizationId the organization of the pool base; rows of any other organization are never candidates
     * @return the eligible rows, ordered by id, with their catalog fetched
     */
    @Query("select c from PracticalChallengeEntity c join fetch c.challengeType ct "
            + "join fetch ct.profile p join fetch p.language "
            + "where (c.challengeId = :motorChallengeId or (c.challengeId is null and c.id = :motorChallengeId)) "
            + "and c.courseCohortId = :courseCohortId and ct.id = :challengeTypeId "
            + "and c.organizationId = :organizationId and c.provisioningStatus = :ready order by c.id")
    List<PracticalChallengeEntity> findPoolCandidates(@Param("motorChallengeId") String motorChallengeId,
            @Param("courseCohortId") String courseCohortId, @Param("challengeTypeId") String challengeTypeId,
            @Param("ready") ProvisioningStatus ready, @Param("organizationId") UUID organizationId);

    /**
     * Finds a challenge and fetches its catalog type in the same query, so
     * the template columns can be read after the repository transaction has
     * closed.
     * @param id the challenge id
     * @return the challenge with its type, or empty when it does not exist
     */
    @Query("select c from PracticalChallengeEntity c join fetch c.challengeType ct "
            + "join fetch ct.profile p join fetch p.language where c.id = :id")
    Optional<PracticalChallengeEntity> findByIdWithType(@Param("id") String id);

    /**
     * Lists only bug-fixing challenge ids for baseline recovery.
     * @return the list of bug-fixing challenge identifiers
     */
    @Query("select c.id from PracticalChallengeEntity c where c.challengeType.id like '%-bug-fixing-v1'")
    List<String> findBugFixingChallengeIds();

    /**
     * Finds a challenge with its catalog type, profile and language fetched in
     * the same query, so the response of an update can be built outside a
     * session without a lazy initialization failure.
     * @param id the challenge id
     * @return the challenge with its catalog, or empty when it does not exist
     */
    @Query("select c from PracticalChallengeEntity c "
            + "join fetch c.challengeType ct join fetch ct.profile p join fetch p.language "
            + "where c.id = :id and c.removedAt is null")
    Optional<PracticalChallengeEntity> findByIdWithCatalog(@Param("id") String id);

    /**
     * Lists the challenges created by a teacher, from the most recent to
     * the oldest.
     * @param userCreatorId the identifier of the teacher who created them
     * @return the challenges of the teacher ordered by creation date descending
     */
    List<PracticalChallengeEntity> findAllByUserCreatorIdOrderByCreationDatetimeDesc(String userCreatorId);

    /**
     * Lists challenges created by a teacher inside one organization.
     * @param userCreatorId the teacher identifier
     * @param organizationId the organization identifier
     * @return the matching challenges ordered by creation date descending
     */
    List<PracticalChallengeEntity> findAllByUserCreatorIdAndOrganizationIdOrderByCreationDatetimeDesc(
            String userCreatorId, UUID organizationId);

    /**
     * Lists the challenges of a course cohort whoever created them, from the most recent to the oldest.
     * @param courseCohortId the cohort the challenges belong to
     * @return the challenges of the cohort ordered by creation date descending
     */
    List<PracticalChallengeEntity> findAllByCourseCohortIdOrderByCreationDatetimeDesc(String courseCohortId);

    /**
     * Lists the challenges of a course cohort inside one organization, whoever created them.
     * @param courseCohortId the cohort the challenges belong to
     * @param organizationId the organization of the caller
     * @return the challenges of the cohort in that organization, from the most recent to the oldest
     */
    List<PracticalChallengeEntity> findAllByCourseCohortIdAndOrganizationIdOrderByCreationDatetimeDesc(
            String courseCohortId, UUID organizationId);

    /**
     * Finds paged pool bases created by a teacher across all organizations.
     * @param userCreatorId the identifier of the teacher
     * @param pageable pagination parameters
     * @return a page of pool bases
     */
    @Query(value = "select c from PracticalChallengeEntity c "
            + "where c.userCreatorId = :userCreatorId and (c.challengeId is null or c.challengeId = c.id) "
            + "order by c.creationDatetime desc, c.id desc",
            countQuery = "select count(c) from PracticalChallengeEntity c "
            + "where c.userCreatorId = :userCreatorId and (c.challengeId is null or c.challengeId = c.id)")
    org.springframework.data.domain.Page<PracticalChallengeEntity> findPoolBasesByUserCreatorId(
            @Param("userCreatorId") String userCreatorId, Pageable pageable);

    /**
     * Finds paged pool bases created by a teacher inside one organization.
     * @param userCreatorId the identifier of the teacher
     * @param organizationId the organization identifier
     * @param pageable pagination parameters
     * @return a page of pool bases
     */
    @Query(value = "select c from PracticalChallengeEntity c "
            + "where c.userCreatorId = :userCreatorId and c.organizationId = :organizationId "
            + "and (c.challengeId is null or c.challengeId = c.id) "
            + "order by c.creationDatetime desc, c.id desc",
            countQuery = "select count(c) from PracticalChallengeEntity c "
            + "where c.userCreatorId = :userCreatorId and c.organizationId = :organizationId "
            + "and (c.challengeId is null or c.challengeId = c.id)")
    org.springframework.data.domain.Page<PracticalChallengeEntity> findPoolBasesByUserCreatorIdAndOrganizationId(
            @Param("userCreatorId") String userCreatorId, @Param("organizationId") UUID organizationId,
            Pageable pageable);

    /**
     * Finds paged pool bases of a course cohort whoever created them.
     * @param courseCohortId the cohort the challenges belong to
     * @param pageable pagination parameters
     * @return a page of pool bases
     */
    @Query(value = "select c from PracticalChallengeEntity c "
            + "where c.courseCohortId = :courseCohortId and (c.challengeId is null or c.challengeId = c.id) "
            + "order by c.creationDatetime desc, c.id desc",
            countQuery = "select count(c) from PracticalChallengeEntity c "
            + "where c.courseCohortId = :courseCohortId and (c.challengeId is null or c.challengeId = c.id)")
    org.springframework.data.domain.Page<PracticalChallengeEntity> findPoolBasesByCourseCohortId(
            @Param("courseCohortId") String courseCohortId, Pageable pageable);

    /**
     * Finds paged pool bases of a course cohort inside one organization, whoever created them.
     * @param courseCohortId the cohort the challenges belong to
     * @param organizationId the organization of the caller
     * @param pageable pagination parameters
     * @return a page of pool bases
     */
    @Query(value = "select c from PracticalChallengeEntity c "
            + "where c.courseCohortId = :courseCohortId and c.organizationId = :organizationId "
            + "and (c.challengeId is null or c.challengeId = c.id) "
            + "order by c.creationDatetime desc, c.id desc",
            countQuery = "select count(c) from PracticalChallengeEntity c "
            + "where c.courseCohortId = :courseCohortId and c.organizationId = :organizationId "
            + "and (c.challengeId is null or c.challengeId = c.id)")
    org.springframework.data.domain.Page<PracticalChallengeEntity> findPoolBasesByCourseCohortIdAndOrganizationId(
            @Param("courseCohortId") String courseCohortId, @Param("organizationId") UUID organizationId,
            Pageable pageable);

    /**
     * Counts every row of each of the given pools, whoever created each row, in one grouped query. A row
     * without a {@code challengeId} belongs to the pool of its own id.
     * @param motorChallengeIds the Motor challenge ids of the pools to count
     * @param organizationId the organization whose rows are counted
     * @return one row per pool that has rows: the Motor challenge id and the number of its rows
     */
    @Query("select coalesce(c.challengeId, c.id), count(c) from PracticalChallengeEntity c "
            + "where coalesce(c.challengeId, c.id) in :motorIds and c.organizationId = :organizationId "
            + "group by coalesce(c.challengeId, c.id)")
    List<Object[]> countPoolRows(@Param("motorIds") Collection<String> motorChallengeIds,
            @Param("organizationId") UUID organizationId);

    /**
     * Lists the rows of the pool of a Motor challenge id: the rows that share the id, the pool base
     * included, and a legacy row without a {@code challengeId} when its own id is that id.
     * @param motorChallengeId the Motor challenge id shared by the pool
     * @param organizationId the organization of the pool; rows of any other organization are never returned
     * @return the rows of the pool, oldest first
     */
    @Query("select c from PracticalChallengeEntity c where (c.challengeId = :motorChallengeId "
            + "or (c.challengeId is null and c.id = :motorChallengeId)) and c.organizationId = :organizationId "
            + "and c.removedAt is null order by c.creationDatetime asc")
    List<PracticalChallengeEntity> findPoolRows(@Param("motorChallengeId") String motorChallengeId,
            @Param("organizationId") UUID organizationId);

    /**
     * Takes the lease of a challenge that is being provisioned and nobody is
     * working on, counting the attempt and stamping the token of the new owner.
     * The conditional update is what makes the provisioning exactly-once under
     * concurrent dispatches: only one caller can match a row whose previous lease
     * is absent or expired. A row that already used its whole attempt budget is
     * never claimed again, so a job that dies hard cannot be re-claimed forever.
     * @param id the challenge id
     * @param provisioning the status a claimable row must have
     * @param now the instant the claim happens, compared with the current lease
     * @param leasedUntil the instant the lease expires
     * @param claimToken the token that fences every write of the claimed run
     * @param maxAttempts the attempt budget; a row that used it is not claimable
     * @return 1 when the row was claimed, 0 when it is not claimable (done, failed, leased, exhausted or unknown)
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.provisioningAttempts = c.provisioningAttempts + 1, "
            + "c.provisioningClaimedUntil = :leasedUntil, c.provisioningClaimToken = :token "
            + "where c.id = :id and c.provisioningStatus = :provisioning "
            + "and c.provisioningAttempts < :maxAttempts "
            + "and (c.provisioningClaimedUntil is null or c.provisioningClaimedUntil < :now)")
    int claimForProvisioning(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("now") Instant now, @Param("leasedUntil") Instant leasedUntil,
            @Param("token") String claimToken, @Param("maxAttempts") int maxAttempts);

    /**
     * Renews the lease of the run that still holds the claim, so a healthy slow
     * run never loses its row to the sweeper. It is token-fenced: a run whose lease
     * was taken over cannot renew.
     * @param id the challenge id
     * @param provisioning the status a renewable row must have
     * @param claimToken the token of the claiming run
     * @param leasedUntil the new instant the lease expires
     * @return 1 when the lease was renewed, 0 when the row is not owned by that token anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.provisioningClaimedUntil = :until "
            + "where c.id = :id and c.provisioningStatus = :provisioning and c.provisioningClaimToken = :token")
    int renewClaim(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("token") String claimToken, @Param("until") Instant leasedUntil);

    /**
     * Lists the ids of the challenges still being provisioned whose lease is
     * absent or expired and that still have attempts left, oldest first, so the
     * sweeper recovers them after a restart or a lost hand-over.
     * @param provisioning the status of the rows looked for
     * @param now the instant compared with the lease
     * @param maxAttempts the attempt budget; exhausted rows are left to {@link #failExhausted}
     * @param page the maximum number of ids to return
     * @return the claimable challenge ids
     */
    @Query("select c.id from PracticalChallengeEntity c where c.provisioningStatus = :provisioning "
            + "and c.provisioningAttempts < :maxAttempts "
            + "and (c.provisioningClaimedUntil is null or c.provisioningClaimedUntil < :now) "
            + "order by c.creationDatetime asc")
    List<String> findDueForProvisioning(@Param("provisioning") ProvisioningStatus provisioning,
            @Param("now") Instant now, @Param("maxAttempts") int maxAttempts, Pageable page);

    /**
     * Gives up the rows that used their whole attempt budget and whose lease
     * expired (a job that died hard after its last claim): they become FAILED
     * instead of staying PROVISIONING forever. The last recorded code is kept.
     * @param provisioning the status of the rows looked for
     * @param failed the FAILED status
     * @param maxAttempts the attempt budget
     * @param fallbackCode the code stored when the row has none
     * @param now the instant of the transition, compared with the lease
     * @return how many rows were failed
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.provisioningStatus = :failed, "
            + "c.provisioningErrorCode = coalesce(c.provisioningErrorCode, :code), c.provisioningClaimedUntil = null, "
            + "c.provisioningClaimToken = null, c.provisioningUpdatedAt = :now "
            + "where c.provisioningStatus = :provisioning and c.provisioningAttempts >= :maxAttempts "
            + "and (c.provisioningClaimedUntil is null or c.provisioningClaimedUntil < :now)")
    int failExhausted(@Param("provisioning") ProvisioningStatus provisioning,
            @Param("failed") ProvisioningStatus failed, @Param("maxAttempts") int maxAttempts,
            @Param("code") String fallbackCode, @Param("now") Instant now);

    /**
     * Records the outcome of a successful provisioning: the version commit, the
     * real repository URL, the baseline comparison, verified sanitization and READY. The update only
     * applies while the row is still owned by the claim token of the run, so it
     * can never revive a lease that a retry or another run already took over.
     * @param id the challenge id
     * @param provisioning the status a row must have to be completed
     * @param ready the READY status
     * @param repositoryUrl the provider URL of the generated repository
     * @param versionCommitSha immutable commit verified free of protected paths before this write
     * @param testsCommitSha preserved tests commit observed during provisioning
     * @param baselineMatches whether the generated tree matches the snapshot, or null when unknown
     * @param claimToken the token of the run that still owns the row
     * @param now the instant of the transition
     * @return 1 when the row was completed, 0 when it is not owned by that token anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.provisioningStatus = :ready, c.versionCommitSha = :sha, "
            + "c.sanitizedTemplateCommitSha = :sha, c.testsVersionCommitSha = :testsSha, "
            + "c.refactoringSourceHash = null, "
            + "c.repositoryUrl = :url, c.provisioningBaselineMatches = :baseline, c.provisioningErrorCode = null, "
            + "c.provisioningClaimedUntil = null, c.provisioningClaimToken = null, c.provisioningUpdatedAt = :now "
            + "where c.id = :id and c.provisioningStatus = :provisioning and c.provisioningClaimToken = :token")
    int markProvisioned(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("ready") ProvisioningStatus ready, @Param("url") String repositoryUrl,
            @Param("sha") String versionCommitSha, @Param("baseline") Boolean baselineMatches,
            @Param("testsSha") String testsCommitSha,
            @Param("token") String claimToken, @Param("now") Instant now);

    /**
     * Records the layout a stack challenge was provisioned with: whether the project lives under the root of its
     * backend component, which is the folder the desktop mounts, or keeps the workdir the challenge always had. The
     * exchange reads it because it reads no repository tree. It is written while the row is still owned by the run
     * and before {@link #markProvisioned}, so a READY row never disagrees with its tree and an attempt created
     * afterwards never reads a stale layout. A lost lease writes nothing, which is safe: the run stops right after.
     * @param id the challenge id
     * @param provisioning the status a row must have
     * @param claimToken the token of the run that still owns the row
     * @param componentsLayout the layout the provisioning produced
     * @return 1 when the row was updated, 0 when it is not owned by that token anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.componentsLayout = :componentsLayout "
            + "where c.id = :id and c.provisioningStatus = :provisioning and c.provisioningClaimToken = :token")
    int markComponentsLayout(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("token") String claimToken, @Param("componentsLayout") boolean componentsLayout);

    /**
     * Reschedules a provisioning attempt that failed with a retryable error: the
     * lease is moved to the instant the next attempt may start, which is the
     * capped backoff, and the code of the failed attempt is kept for the status.
     * The write is fenced by the claim token, so a stale run cannot postpone a
     * live run's lease.
     * @param id the challenge id
     * @param provisioning the status a row must have
     * @param claimToken the token of the run that still owns the row
     * @param errorCode the stable code of the failed attempt
     * @param claimedUntil the instant the next attempt may start
     * @param now the instant of the transition
     * @return 1 when the row was rescheduled, 0 when it is not owned by that token anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.provisioningErrorCode = :code, "
            + "c.provisioningClaimedUntil = :until, c.provisioningUpdatedAt = :now "
            + "where c.id = :id and c.provisioningStatus = :provisioning and c.provisioningClaimToken = :token")
    int releaseForRetry(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("token") String claimToken, @Param("code") String errorCode,
            @Param("until") Instant claimedUntil, @Param("now") Instant now);

    /**
     * Marks a provisioning FAILED with its stable error code, releasing the lease
     * and its token so nothing keeps claiming it until a manual retry. The write
     * is fenced by the claim token: a stale run that lost its lease can never
     * fail a live one.
     * @param id the challenge id
     * @param provisioning the status a row must have
     * @param failed the FAILED status
     * @param claimToken the token of the run that still owns the row
     * @param errorCode the stable code of the failure
     * @param now the instant of the transition
     * @return 1 when the row was marked, 0 when it is not owned by that token anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.provisioningStatus = :failed, c.provisioningErrorCode = :code, "
            + "c.provisioningClaimedUntil = null, c.provisioningClaimToken = null, c.provisioningUpdatedAt = :now "
            + "where c.id = :id and c.provisioningStatus = :provisioning and c.provisioningClaimToken = :token")
    int markFailed(@Param("id") String id, @Param("provisioning") ProvisioningStatus provisioning,
            @Param("failed") ProvisioningStatus failed, @Param("token") String claimToken,
            @Param("code") String errorCode, @Param("now") Instant now);

    /**
     * Queues a FAILED provisioning again with a fresh attempt budget. The
     * conditional update makes concurrent retries idempotent.
     * @param id the challenge id
     * @param failed the status a row must have to be requeued
     * @param provisioning the PROVISIONING status
     * @param now the instant of the transition
     * @return 1 when the row was requeued, 0 when it is not FAILED anymore
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.provisioningStatus = :provisioning, "
            + "c.provisioningErrorCode = null, c.provisioningAttempts = 0, c.provisioningClaimedUntil = null, "
            + "c.provisioningClaimToken = null, c.provisioningUpdatedAt = :now "
            + "where c.id = :id and c.provisioningStatus = :failed")
    int requeueFailed(@Param("id") String id, @Param("failed") ProvisioningStatus failed,
            @Param("provisioning") ProvisioningStatus provisioning, @Param("now") Instant now);

    /**
     * Stores an edited statement of a challenge whose repository does not exist
     * yet, without touching any provisioning column: a full-row write from the
     * request thread could otherwise overwrite the state the background job is
     * moving. The conditional update is what proves the repository is still
     * absent at write time.
     * @param id the challenge id
     * @param ready the READY status the row must not have
     * @param statement the new statement
     * @return 1 when the statement was stored, 0 when the challenge became READY
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.statement = :statement, c.sanitizedTemplateCommitSha = null "
            + "where c.id = :id and c.provisioningStatus <> :ready")
    int updateStatementWhileNotReady(@Param("id") String id, @Param("ready") ProvisioningStatus ready,
            @Param("statement") String statement);

    /**
     * Moves the compatibility read model of the template to the map of the
     * version just finalized. It is a targeted update, never a full-row write:
     * the provisioning state may be changing concurrently.
     * @param id the challenge id
     * @param versionCommitSha current main branch commit, or null when main is absent
     * @param testsVersionCommitSha current tests branch commit, or null when absent
     * @param sanitizedTemplateCommitSha certified main commit, or null when untrusted
     * @param clearRefactoringSourceHash whether the starter identity hash must be forgotten
     * @return 1 when the challenge exists
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.versionCommitSha = :versionCommitSha, "
            + "c.testsVersionCommitSha = :testsVersionCommitSha, "
            + "c.sanitizedTemplateCommitSha = :sanitizedTemplateCommitSha, "
            + "c.refactoringSourceHash = case when :clearRefactoringSourceHash = true "
            + "then null else c.refactoringSourceHash end where c.id = :id")
    int recordTemplateVersionReadModel(@Param("id") String id,
            @Param("versionCommitSha") String versionCommitSha,
            @Param("testsVersionCommitSha") String testsVersionCommitSha,
            @Param("sanitizedTemplateCommitSha") String sanitizedTemplateCommitSha,
            @Param("clearRefactoringSourceHash") boolean clearRefactoringSourceHash);

    /**
     * Records the starter identity hash only while the challenge still points at the exact
     * template and tests the baseline was computed from. This targeted update never rewrites
     * the template pointer or any authoring column.
     * @param id the challenge id
     * @param sourceHash the identity hash of the starter
     * @param templateCommitSha the template commit the hash was computed from
     * @param testsVersionCommitSha the tests commit the hash was computed from
     * @return 1 when the row still matched and was updated, 0 when the challenge moved
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.refactoringSourceHash = :sourceHash "
            + "where c.id = :id and c.versionCommitSha = :templateCommitSha "
            + "and c.testsVersionCommitSha = :testsVersionCommitSha")
    int recordRefactoringSourceHashIfCurrent(@Param("id") String id,
            @Param("sourceHash") String sourceHash,
            @Param("templateCommitSha") String templateCommitSha,
            @Param("testsVersionCommitSha") String testsVersionCommitSha);

    /**
     * Certifies the main branch of a version after a provider readback proved
     * its content excludes protected paths. It only applies while the read model
     * still points at that exact version and nothing certified it yet.
     * @param id the challenge id
     * @param commitSha the main commit to certify
     * @return 1 when the certification was recorded
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.sanitizedTemplateCommitSha = :commitSha "
            + "where c.id = :id and c.versionCommitSha = :commitSha "
            + "and c.sanitizedTemplateCommitSha is null")
    int certifySanitizedTemplateCommitSha(@Param("id") String id, @Param("commitSha") String commitSha);

    /**
     * Records the main commit produced by a repository-backed statement edit and
     * clears the sanitized certification until a fresh readback certifies it.
     * @param id the challenge id
     * @param commitSha the new main commit
     * @return 1 when the challenge exists
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.versionCommitSha = :commitSha, "
            + "c.sanitizedTemplateCommitSha = case when c.versionCommitSha = :commitSha "
            + "then c.sanitizedTemplateCommitSha else null end where c.id = :id")
    int recordStatementVersion(@Param("id") String id, @Param("commitSha") String commitSha);

    /**
     * Publishes a repository-backed statement edit only while the challenge
     * still points at the main commit the edit produced. The shared version
     * ledger already moved the read model to the accepted main, so this write
     * must neither rewind the pointer nor overwrite a statement published by a
     * newer version accepted while the edit was in flight.
     * @param id the challenge id
     * @param commitSha the accepted main commit the statement was derived against
     * @param statement the new statement
     * @return 1 when the statement was published, 0 when a newer version won
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.statement = :statement "
            + "where c.id = :id and c.versionCommitSha = :commitSha")
    int publishStatementAtVersion(@Param("id") String id, @Param("commitSha") String commitSha,
            @Param("statement") String statement);

    /**
     * Stores an applied statement edit without a full-row write, so the template
     * read model finalized by the version ledger is never overwritten.
     * @param id the challenge id
     * @param statement the new statement
     * @return 1 when the challenge exists
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PracticalChallengeEntity c set c.statement = :statement where c.id = :id")
    int updateStatement(@Param("id") String id, @Param("statement") String statement);

    /**
     * Reads only the statement of a challenge, so a caller compares against the stored value
     * and not against an entity loaded earlier.
     * @param id the challenge id
     * @return the stored statement, empty when the challenge has none
     */
    @Query("select c.statement from PracticalChallengeEntity c where c.id = :id")
    Optional<String> findStatementById(@Param("id") String id);

    /**
     * Tells whether any challenge currently selects an evaluation profile.
     * @param evaluationProfileId the exact profile identifier
     * @return true when at least one challenge selects it
     */
    boolean existsByEvaluationProfileId(UUID evaluationProfileId);

    /**
     * Finds bounded candidates whose stored repository URL ends with the
     * already-escaped suffix pattern. The caller builds the pattern with the
     * {@code escape '!'} character and must canonicalize every candidate
     * against the trusted configuration: this prefilter is not the
     * authorization decision. It uses the stored provider URL because the
     * challenge table does not keep a canonical owner/name column.
     * @param pattern the lower-case suffix pattern, escaped for the query
     * @param page the bounded result window
     * @return the candidates, at most the requested page size
     */
    @Query("select c from PracticalChallengeEntity c "
            + "where lower(c.repositoryUrl) like :pattern escape '!' order by c.id")
    List<PracticalChallengeEntity> findCandidatesByRepositoryFullName(@Param("pattern") String pattern, Pageable page);

    /**
     * Lists the provisioned challenges whose template ledger has no accepted or partial version, ordered by id so a
     * caller can page through them. They became READY before the provisioning job seeded the ledger, and a
     * publication freeze refuses them with TEMPLATE_VERSION_PENDING until a baseline is recorded.
     * @param ready the READY status; a null status also counts as ready
     * @param afterId the last id already read, or an empty string to start
     * @param page the page size
     * @return the id, main sha and tests sha of each challenge
     */
    @Query("select new ar.edu.utn.frc.tup.p4.workspace.provisioning.UnversionedTemplate("
            + "c.id, c.versionCommitSha, c.testsVersionCommitSha) from PracticalChallengeEntity c "
            + "where (c.provisioningStatus = :ready or c.provisioningStatus is null) "
            + "and c.versionCommitSha is not null and c.id > :afterId "
            + "and not exists (select v.id from ChallengeTemplateVersionEntity v where v.challengeId = c.id "
            + "and v.state in (ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState.ACCEPTED, "
            + "ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionState.PARTIAL)) "
            + "order by c.id")
    List<ar.edu.utn.frc.tup.p4.workspace.provisioning.UnversionedTemplate> findReadyWithoutTemplateVersion(
            @Param("ready") ProvisioningStatus ready, @Param("afterId") String afterId, Pageable page);
}
