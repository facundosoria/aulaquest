package com.utn.socialnotifications.notifications.externalgroup;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Idempotency rows of the external-group consumer.
 */
public interface CourseExternalBroadcastRepository
        extends JpaRepository<CourseExternalBroadcast, CourseExternalBroadcastId> {
}
