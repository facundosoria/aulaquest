package com.utn.socialnotifications.chat.retention.repository;

import com.utn.socialnotifications.chat.retention.model.CourseRetentionProcessedEvent;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Storage for idempotency tracking of course retention start events (HU 5/2 - T03).
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public interface CourseRetentionProcessedEventRepository extends JpaRepository<CourseRetentionProcessedEvent, UUID> {
}
