package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for cohort GitHub App installation flows.
 */
@Repository
public interface CohortGitInstallationFlowRepository extends JpaRepository<CohortGitInstallationFlow, UUID> {

    /** JPQL literal of the pending status. */
    String PENDING_STATUS = "ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlowStatus.PENDING";

    /** JPQL literal of the consumed status. */
    String CONSUMED_STATUS = "ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlowStatus.CONSUMED";

    /** JPQL literal of the cancelled status. */
    String CANCELLED_STATUS = "ar.edu.utn.frc.tup.p4.entities.CohortGitInstallationFlowStatus.CANCELLED";

    /** Prefix shared by the atomic flow update queries. */
    String UPDATE_PREFIX = "update CohortGitInstallationFlow f set f.status = ";

    /** JPQL parameter name for the current instant. */
    String NOW_PARAMETER = "now";

    /**
     * Finds a flow by the hash of its state.
     *
     * @param stateHash SHA-256 hash of the raw state
     * @return flow when the state was issued
     */
    Optional<CohortGitInstallationFlow> findByStateHash(String stateHash);

    /**
     * Finds the unexpired pending flow of a cohort, if any. The partial unique
     * index allows at most one such row per cohort.
     *
     * @param courseCohortId cohort identifier
     * @param now current instant
     * @return pending unexpired flow when one exists
     */
    @Query("select f from CohortGitInstallationFlow f "
            + "where f.courseCohortId = :courseCohortId and f.status = " + PENDING_STATUS
            + " and f.expiresAt > :now")
    Optional<CohortGitInstallationFlow> findPendingNonexpired(
            @Param("courseCohortId") UUID courseCohortId, @Param(NOW_PARAMETER) Instant now);

    /**
     * Cancels only the expired pending flows of a cohort so an expired state
     * can be replaced without touching an unexpired flow owned by any actor.
     *
     * @param courseCohortId cohort identifier
     * @param now current instant
     * @return number of flows cancelled
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(UPDATE_PREFIX + CANCELLED_STATUS
            + ", f.lastUpdatedDatetime = :now "
            + "where f.courseCohortId = :courseCohortId and f.status = " + PENDING_STATUS
            + " and f.expiresAt <= :now")
    int cancelExpiredPendingByCohort(@Param("courseCohortId") UUID courseCohortId, @Param(NOW_PARAMETER) Instant now);

    /**
     * Binds the first positive installation ID, allowing only retries of that ID.
     * @param stateHash hash of the callback state
     * @param installationId positive installation identifier
     * @param now current instant
     * @return 1 when the pending flow accepts this ID, 0 otherwise
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update CohortGitInstallationFlow f set f.verificationInstallationId = :installationId, "
            + "f.lastUpdatedDatetime = :now where f.stateHash = :stateHash and f.status = " + PENDING_STATUS
            + " and f.expiresAt > :now and (f.verificationInstallationId is null "
            + "or f.verificationInstallationId = :installationId)")
    int claimVerificationIfPending(@Param("stateHash") String stateHash,
                                   @Param("installationId") long installationId,
                                   @Param(NOW_PARAMETER) Instant now);

    /**
     * Atomically consumes a pending, unexpired flow.
     *
     * @param flowId flow identifier
     * @param now current instant
     * @param installationId numeric ID, or null for a legacy unbound callback
     * @return 1 when consumed, 0 when already settled
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(UPDATE_PREFIX + CONSUMED_STATUS
            + ", f.consumedAt = :now, f.lastUpdatedDatetime = :now "
            + "where f.id = :flowId and f.status = " + PENDING_STATUS
            + " and f.expiresAt > :now and (f.verificationInstallationId is null "
            + "or f.verificationInstallationId = :installationId)")
    int consumeIfPendingAndNotExpired(@Param("flowId") UUID flowId, @Param(NOW_PARAMETER) Instant now,
                                      @Param("installationId") Long installationId);

    /**
     * Atomically cancels a pending, unexpired flow owned by an actor.
     * @param flowId flow identifier
     * @param actorUserId actor that must own the flow
     * @param now current instant
     * @return 1 when this caller cancelled it, 0 otherwise
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(UPDATE_PREFIX + CANCELLED_STATUS
            + ", f.lastUpdatedDatetime = :now "
            + "where f.id = :flowId and f.status = " + PENDING_STATUS
            + " and f.actorUserId = :actorUserId and f.expiresAt > :now")
    int cancelIfPendingAndNotExpired(@Param("flowId") UUID flowId,
                                     @Param("actorUserId") UUID actorUserId,
                                     @Param(NOW_PARAMETER) Instant now);

    /**
     * Atomically cancels a pending, unexpired flow without an actor check, as
     * the public callback has no authenticated actor.
     *
     * @param flowId flow identifier
     * @param now current instant
     * @return 1 when this caller cancelled it, 0 otherwise
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(UPDATE_PREFIX + CANCELLED_STATUS
            + ", f.lastUpdatedDatetime = :now "
            + "where f.id = :flowId and f.status = " + PENDING_STATUS
            + " and f.expiresAt > :now")
    int cancelIfPendingAndNotExpiredById(@Param("flowId") UUID flowId, @Param(NOW_PARAMETER) Instant now);
}
