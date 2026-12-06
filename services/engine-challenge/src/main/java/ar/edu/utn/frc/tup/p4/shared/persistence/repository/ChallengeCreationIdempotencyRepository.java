package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCreationIdempotencyEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeCreationIdempotencyId;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Persistence for challenge creation idempotency claims. */
// PMD CommentSize choca con Checkstyle, que exige @param/@return: se documenta igual y se silencia solo esta regla.
@SuppressWarnings("PMD.CommentSize")
public interface ChallengeCreationIdempotencyRepository
        extends JpaRepository<ChallengeCreationIdempotencyEntity, ChallengeCreationIdempotencyId> {
    /** Claims the key for this author unless a row already holds it; a concurrent claim waits for the first.
     * @param organizationId organization of the author
     * @param authorId author the key belongs to
     * @param key idempotency key sent by the client
     * @param fingerprint digest of the request the key came with
     * @return 1 when this call claimed the key, 0 when it was already claimed
     */
    @Modifying
    @Query(value = "INSERT INTO challenge_creation_idempotency "
            + "(organization_id, author_id, idempotency_key, request_fingerprint) "
            + "VALUES (:organizationId, :authorId, :key, :fingerprint) "
            + "ON CONFLICT (organization_id, author_id, idempotency_key) DO NOTHING", nativeQuery = true)
    int claim(@Param("organizationId") UUID organizationId, @Param("authorId") UUID authorId,
            @Param("key") String key, @Param("fingerprint") String fingerprint);

    /** Reads the claim holding its row lock until the transaction ends.
     * @param organizationId organization of the author
     * @param authorId author the key belongs to
     * @param key idempotency key sent by the client
     * @return the claim, when it exists
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from ChallengeCreationIdempotencyEntity i where i.organizationId = :organizationId "
            + "and i.authorId = :authorId and i.idempotencyKey = :key")
    Optional<ChallengeCreationIdempotencyEntity> findForUpdate(@Param("organizationId") UUID organizationId,
            @Param("authorId") UUID authorId, @Param("key") String key);
}
