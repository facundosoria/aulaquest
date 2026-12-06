package com.utn.socialnotifications.notifications.category.dto;

import com.utn.socialnotifications.notifications.category.model.NotificationTypeCategory;
import java.time.Instant;

/**
 * Admin view of one type mapping.
 *
 * @param notificationType notification type.
 * @param categoryCode category it belongs to.
 * @param updatedBy admin that last changed the mapping.
 * @param updatedAt last change.
 */
public record TypeMappingResponse(String notificationType, String categoryCode, String updatedBy,
                                  Instant updatedAt) {

    /**
     * Builds the response from a mapping row.
     *
     * @param mapping mapping row.
     * @return response.
     */
    public static TypeMappingResponse from(final NotificationTypeCategory mapping) {
        return new TypeMappingResponse(mapping.getNotificationType(), mapping.getCategoryCode(),
                mapping.getUpdatedBy(), mapping.getUpdatedAt());
    }
}
