package com.utn.socialnotifications.notifications.category.repository;

import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * Persistence for notification type to category mappings.
 */
@SuppressWarnings("PMD.CommentSize")
public interface NotificationTypeCategoryRepository extends JpaRepository<NotificationTypeCategory, String> {

    /**
     * Lists every mapping in type order.
     *
     * @return mappings by notification type.
     */
    List<NotificationTypeCategory> findAllByOrderByNotificationTypeAsc();

    /**
     * Lists the mappings of one category.
     *
     * @param categoryCode category code.
     * @return mappings of that category.
     */
    List<NotificationTypeCategory> findByCategoryCode(String categoryCode);

    /**
     * Lists the types present in the bell that have no mapping, so they resolve to {@code OTHER}.
     *
     * @return distinct unmapped notification types, ascending.
     */
    @Query("""
            SELECT DISTINCT u.notificationType FROM UserNotification u
            WHERE u.notificationType IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM NotificationTypeCategory m WHERE m.notificationType = u.notificationType)
            ORDER BY u.notificationType
            """)
    List<String> findUnmappedTypes();
}
