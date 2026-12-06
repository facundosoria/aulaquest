package com.utn.socialnotifications.notifications.preference.repository;

import com.utn.socialnotifications.notifications.preference.model.NotificationChannelPreference;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannelPreferenceId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Persistence for per-channel notification preferences.
 */
@Repository
public interface NotificationChannelPreferenceRepository
        extends JpaRepository<NotificationChannelPreference, NotificationChannelPreferenceId> {

    /**
     * Lists every channel cell of a user.
     *
     * @param userId user identifier.
     * @return stored cells.
     */
    List<NotificationChannelPreference> findByUserId(UUID userId);

    /**
     * Finds one cell.
     *
     * @param userId user identifier.
     * @param category category code.
     * @param channel channel name.
     * @return the cell, if stored.
     */
    Optional<NotificationChannelPreference> findByUserIdAndCategoryAndChannel(UUID userId, String category,
                                                                              String channel);
}
