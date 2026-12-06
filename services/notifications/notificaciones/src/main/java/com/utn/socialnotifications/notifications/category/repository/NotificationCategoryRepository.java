package com.utn.socialnotifications.notifications.category.repository;

import com.utn.socialnotifications.notifications.category.model.NotificationCategory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Persistence for notification categories.
 */
public interface NotificationCategoryRepository extends JpaRepository<NotificationCategory, String> {

    /**
     * Lists every category in filter order.
     *
     * @return categories by sort order, then code.
     */
    List<NotificationCategory> findAllByOrderBySortOrderAscCodeAsc();
}
