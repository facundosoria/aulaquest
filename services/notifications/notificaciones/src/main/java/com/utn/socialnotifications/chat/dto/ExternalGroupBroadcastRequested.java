package com.utn.socialnotifications.chat.dto;

import java.util.UUID;

/**
 * A course-group broadcast ready for the outbox. Chat does not send it.
 *
 * @param eventId envelope id, so a repeated consume is the same broadcast.
 * @param courseId course the group belongs to, and the record key.
 * @param envelopeJson serialized envelope, the bytes the relay will publish.
 */
public record ExternalGroupBroadcastRequested(UUID eventId, UUID courseId, String envelopeJson) {
}
