package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.GitInstallationFlow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the temporary installation flows.
 */
public interface GitInstallationFlowRepository extends JpaRepository<GitInstallationFlow, UUID> {

    /** Name of the reference instant query parameter. */
    String NOW_PARAMETER = "now";

    /** Name of the state hash query parameter. */
    String STATE_HASH_PARAMETER = "stateHash";

    /**
     * Finds a flow by the hash of its state.
     * @param stateHash SHA-256 hex of the state
     * @return the flow, if any
     */
    Optional<GitInstallationFlow> findByStateHash(String stateHash);

    /**
     * Tells whether the archived pre-V157 history contains a state hash. It only
     * distinguishes an own legacy state from a foreign one: the archived row is
     * never consumed, assigned a tenant or reported as a success.
     * @param stateHash SHA-256 hex of the state
     * @return true when the archived history has that hash
     */
    @Query(value = "select exists(select 1 from administration.git_installation_flow_legacy "
            + "where state_hash = :stateHash)", nativeQuery = true)
    boolean existsLegacyStateHash(@Param(STATE_HASH_PARAMETER) String stateHash);

    /**
     * Tells whether an organization has a flow that is neither consumed nor expired.
     * @param organizationId organization to check
     * @param now reference instant
     * @return true when a pending flow exists
     */
    boolean existsByOrganizationIdAndConsumedAtIsNullAndExpiresAtAfter(UUID organizationId, Instant now);

    /**
     * Binds an installation id to a pending flow atomically; a retry with the
     * same id is idempotent and a different id is rejected.
     * @param stateHash SHA-256 hex of the state
     * @param installationId installation id received from GitHub
     * @param now reference instant
     * @return 1 when this call bound or confirmed the id, 0 otherwise
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update GitInstallationFlow f set f.verificationInstallationId = :installationId "
            + "where f.stateHash = :stateHash and f.consumedAt is null and f.expiresAt > :now "
            + "and (f.verificationInstallationId is null or f.verificationInstallationId = :installationId)")
    int claimVerificationIfPending(@Param(STATE_HASH_PARAMETER) String stateHash,
                                   @Param("installationId") Long installationId,
                                   @Param(NOW_PARAMETER) Instant now);

    /**
     * Consumes a pending flow bound to the same id; a replay gets zero rows.
     * @param stateHash SHA-256 hex of the state
     * @param installationId installation id received from GitHub
     * @param now reference instant
     * @return 1 when this call consumed the flow, 0 otherwise
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update GitInstallationFlow f set f.consumedAt = :now, f.installationId = :installationId "
            + "where f.stateHash = :stateHash and f.consumedAt is null and f.expiresAt > :now "
            + "and (f.verificationInstallationId is null or f.verificationInstallationId = :installationId)")
    int consume(@Param(STATE_HASH_PARAMETER) String stateHash,
                @Param("installationId") Long installationId,
                @Param(NOW_PARAMETER) Instant now);

    /**
     * Cancels a flow atomically: invalidates its state.
     * @param stateHash SHA-256 hex of the state
     * @param now reference instant
     * @return 1 when this call cancelled the flow, 0 otherwise
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update GitInstallationFlow f set f.consumedAt = :now "
            + "where f.stateHash = :stateHash and f.consumedAt is null and f.expiresAt > :now")
    int cancel(@Param(STATE_HASH_PARAMETER) String stateHash,
               @Param(NOW_PARAMETER) Instant now);

    /**
     * Marks expired flows of one organization as consumed to release its pending slot.
     * @param organizationId organization to clean up
     * @param now reference instant
     * @return number of expired flows marked
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update GitInstallationFlow f set f.consumedAt = :now "
            + "where f.organizationId = :organizationId and f.consumedAt is null and f.expiresAt <= :now")
    int expirePendingFlows(@Param("organizationId") UUID organizationId,
                           @Param(NOW_PARAMETER) Instant now);
}
