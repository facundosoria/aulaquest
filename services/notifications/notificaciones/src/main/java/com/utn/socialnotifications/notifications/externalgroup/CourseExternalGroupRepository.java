package com.utn.socialnotifications.notifications.externalgroup;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Course external-group rows.
 */
public interface CourseExternalGroupRepository extends JpaRepository<CourseExternalGroup, UUID> {

    /**
     * Finds the courses bound to one Telegram group. Two comisiones may share a group.
     *
     * @param telegramChatId group chat id.
     * @return matching course rows.
     */
    List<CourseExternalGroup> findByTelegramChatId(String telegramChatId);
}
