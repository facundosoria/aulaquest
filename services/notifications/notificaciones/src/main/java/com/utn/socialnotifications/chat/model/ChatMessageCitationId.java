package com.utn.socialnotifications.chat.model;

import java.io.Serializable;
import java.util.UUID;

/**
 * Composite identifier for a citation position within a message.
 *
 * @param messageId generated message identifier.
 * @param position zero-based position inside the answer.
 */
public record ChatMessageCitationId(UUID messageId, Integer position) implements Serializable {
}
