package com.utn.socialnotifications.notifications.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

/**
 * One page of the bell listing plus the metadata the client needs to move between pages.
 *
 * @param items notifications in the requested page, newest first.
 * @param page zero-based page index that was applied.
 * @param size page size that was applied.
 * @param total total notification count for the calling user (read and unread combined).
 * @param totalPages number of pages for {@code total} and {@code size}. Zero when the user has none.
 * @param hasNext whether another page exists after this one.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record UserNotificationsResponse(
        List<UserNotificationDTO> items,
        int page,
        int size,
        long total,
        int totalPages,
        boolean hasNext) {
}
