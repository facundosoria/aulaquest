package com.utn.socialnotifications.notifications.category.repository;

import com.utn.socialnotifications.notifications.category.model.NotificationCategoryAudit;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence for the append-only category catalog audit.
 */
public interface NotificationCategoryAuditRepository extends JpaRepository<NotificationCategoryAudit, Long> {
}
