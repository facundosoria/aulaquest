package com.utn.socialnotifications.notifications.repository;

import com.utn.socialnotifications.notifications.model.ReminderDispatchLog;
import com.utn.socialnotifications.notifications.model.ReminderEventType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence repository for dispatched reminder control logs.
 */
public interface ReminderDispatchLogRepository extends JpaRepository<ReminderDispatchLog, UUID> {

    /**
     * Checks if a reminder of a specific type has already been recorded for a student.
     *
     * @param studentId target student identifier.
     * @param eventType reminder event type.
     * @return true if already dispatched, false otherwise.
     */
    boolean existsByStudentIdAndEventType(UUID studentId, ReminderEventType eventType);

    /**
     * Finds a dispatch log entry for a specific student and reminder type.
     *
     * @param studentId target student identifier.
     * @param eventType reminder event type.
     * @return optional containing the log entry if present.
     */
    Optional<ReminderDispatchLog> findByStudentIdAndEventType(UUID studentId, ReminderEventType eventType);

    /**
     * Registers a new reminder dispatch log entry.
     *
     * @param studentId target student identifier.
     * @param eventType reminder event type.
     * @return saved log entity.
     */
    default ReminderDispatchLog register(final UUID studentId, final ReminderEventType eventType) {
        return save(new ReminderDispatchLog(UUID.randomUUID(), studentId, eventType, Instant.now()));
    }
}
