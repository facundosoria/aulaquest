package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Persistence of the pairing codes.
 */
public interface PairingCodeJpaRepository extends JpaRepository<PairingCodeEntity, UUID> {

    /**
     * Finds a code by the hash of its value.
     * @param codeHash HMAC of the normalized code
     * @return the code, when known
     */
    Optional<PairingCodeEntity> findByCodeHash(String codeHash);

    /**
     * Tells whether a code with that hash already exists.
     * @param codeHash HMAC of the normalized code
     * @return true when taken
     */
    boolean existsByCodeHash(String codeHash);

    /**
     * Counts the codes issued for an attempt since a moment.
     * @param attemptId the attempt
     * @param since lower bound of the creation time
     * @return how many codes were issued
     */
    long countByAttemptIdAndCreatedAtAfter(String attemptId, Instant since);

    /**
     * Finds the oldest code issued for an attempt since a moment.
     * @param attemptId the attempt
     * @param since lower bound of the creation time
     * @return the oldest code inside the window
     */
    Optional<PairingCodeEntity> findFirstByAttemptIdAndCreatedAtAfterOrderByCreatedAtAsc(
            String attemptId, Instant since);

    /**
     * Invalidates the live code of an attempt, if any.
     * @param attemptId the attempt
     * @param now the invalidation moment
     * @return how many codes were invalidated
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PairingCodeEntity c set c.invalidatedAt = :now, c.liveAttemptId = null "
            + "where c.liveAttemptId = :attemptId")
    int invalidateLive(@Param("attemptId") String attemptId, @Param("now") Instant now);

    /**
     * Marks a code as consumed only if it is still unused, not replaced and not
     * expired. Being one conditional statement, two parallel calls cannot both win.
     * @param codeHash HMAC of the normalized code
     * @param now the consumption moment
     * @return 1 when this call consumed the code, 0 otherwise
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update PairingCodeEntity c set c.consumedAt = :now, c.liveAttemptId = null "
            + "where c.codeHash = :codeHash and c.consumedAt is null and c.invalidatedAt is null "
            + "and c.expiresAt > :now")
    int consume(@Param("codeHash") String codeHash, @Param("now") Instant now);
}
