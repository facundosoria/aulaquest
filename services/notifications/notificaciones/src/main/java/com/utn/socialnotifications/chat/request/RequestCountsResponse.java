package com.utn.socialnotifications.chat.request;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Pending requests per folder, for the badges.
 *
 * @param inbox requests from people who share a course with the caller.
 * @param spam requests from everybody else.
 */
public record RequestCountsResponse(
        @JsonProperty("inbox") long inbox,
        @JsonProperty("spam") long spam) {
}
