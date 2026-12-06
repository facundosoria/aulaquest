package com.utn.socialnotifications.notifications.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * API response carrying the unread notification count for the calling user, used by the bell badge.
 *
 * @param count number of unread notifications.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@SuppressWarnings("PMD.CommentSize")
public record UnreadCountResponse(long count) {
}
