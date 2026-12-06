package ar.edu.utn.frc.tup.p4.llm.motor;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Pageable;
import java.util.Optional;
import java.util.UUID;

/** Durable notifications, including acknowledged announcements. */
public interface MotorDeliveryRepository extends JpaRepository<MotorDeliveryEntity, UUID> {
    /** Retrieves the original announcement or correction.
     * @param attemptId owning attempt
     * @param identityKey logical event key
     * @return notification when present
     */
    Optional<MotorDeliveryEntity> findByAttemptIdAndIdentityKey(String attemptId, String identityKey);
    /** Finds eligible rows without blocked dependencies starving the batch.
     * @param now retry cutoff
     * @param page batch limit
     * @return eligible notifications
     */
    @Query("select n from MotorDeliveryEntity n where n.status = 'PENDING' and n.nextAttemptAt <= :now "
            + "and exists (select attempt.id from AttemptEntity attempt join attempt.practicalChallenge challenge "
            + "where attempt.id = n.attemptId and attempt.organizationId = n.organizationId "
            + "and challenge.organizationId = n.organizationId) "
            + "and (n.kind = 'ANNOUNCEMENT' "
            + "or exists (select a.id from MotorDeliveryEntity a where a.attemptId = n.attemptId "
            + "and a.organizationId = n.organizationId "
            + "and a.identityKey = 'ANNOUNCEMENT' and a.status = 'DELIVERED') "
            + "or (n.kind = 'CORRECTION' and exists (select t.id from AttemptEntity t "
            + "where t.id = n.attemptId and t.organizationId = n.organizationId and t.llmAllowed = false))) "
            + "order by n.createdAt asc")
    List<MotorDeliveryEntity> findReady(Instant now, Pageable page);
    /** Serializes state updates without locking across network calls.
     * @param id notification identity
     * @return locked notification
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select notification from MotorDeliveryEntity notification where notification.id = :id and exists "
            + "(select attempt.id from AttemptEntity attempt join attempt.practicalChallenge challenge "
            + "where attempt.id = notification.attemptId and attempt.organizationId = notification.organizationId "
            + "and challenge.organizationId = notification.organizationId)")
    Optional<MotorDeliveryEntity> findByIdForUpdate(UUID id);
    /** Finds a denied attempt.
     * @param attemptId owning attempt
     * @return the attempt id when it exists and denies the AI
     */
    @Query("select a.id from AttemptEntity a where a.id = :attemptId and a.llmAllowed = false")
    Optional<String> findLlmDisabledAttempt(String attemptId);
}
