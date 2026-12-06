package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.GoalNotificationEntity;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalNotificationType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Repository interface for managing collective goal notification intents
 * ({@link GoalNotificationEntity}, US-9479 T02 / Task-9560).
 */
@Repository
public interface GoalNotificationRepository extends JpaRepository<GoalNotificationEntity, Long> {

    /**
     * Reads a batch of notification intent rows in the given status, ordered
     * by primary key ascending.
     *
     * @param status status filter (e.g. {@link GoalNotificationStatus#PENDING})
     * @param pageable pagination parameters defining the batch size
     * @return batch of matching notification rows
     */
    List<GoalNotificationEntity> findByStatusOrderByIdAsc(GoalNotificationStatus status, Pageable pageable);

    /**
     * Finds all notification intents associated with a collective goal identifier.
     *
     * @param goalId collective goal identifier
     * @return list of matching notifications
     */
    List<GoalNotificationEntity> findByGoalId(Long goalId);

    /**
     * Checks if a notification intent of the given event type already exists
     * for the specified goal identifier.
     *
     * @param goalId collective goal identifier
     * @param eventType notification event type
     * @return true if an intent already exists, false otherwise
     */
    boolean existsByGoalIdAndEventType(Long goalId, GoalNotificationType eventType);
}
