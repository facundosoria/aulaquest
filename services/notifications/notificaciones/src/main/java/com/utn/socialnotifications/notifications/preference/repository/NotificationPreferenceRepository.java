package com.utn.socialnotifications.notifications.preference.repository;

import com.utn.socialnotifications.notifications.preference.model.NotificationPreference;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreferenceId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Persistence for user notification preferences (HU-19).
 */
@Repository
public interface NotificationPreferenceRepository
        extends JpaRepository<NotificationPreference, NotificationPreferenceId> {

    /**
     * Lists all preferences for a user.
     *
     * @param userId user identifier.
     * @return list of preferences for this user.
     */
    List<NotificationPreference> findByUserId(UUID userId);

    /**
     * Finds a single preference by user and category.
     *
     * @param userId user identifier.
     * @param category category code.
     * @return optional preference.
     */
    Optional<NotificationPreference> findByUserIdAndCategory(UUID userId, String category);
}
