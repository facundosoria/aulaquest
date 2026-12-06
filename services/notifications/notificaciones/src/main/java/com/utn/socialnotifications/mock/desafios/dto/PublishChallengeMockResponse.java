package com.utn.socialnotifications.mock.desafios.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.UUID;

/**
 * Acknowledgment of a desafío publish.
 *
 * @param eventId published event identifier.
 * @param notifiedCount students notified.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PublishChallengeMockResponse(
        UUID eventId,
        int notifiedCount
) {
}
