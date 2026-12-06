package com.utn.socialnotifications.chat.pin;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.UUID;

/**
 * Body of pinning a message.
 *
 * @param messageId message to pin.
 */
public record PinMessageRequest(@JsonProperty("message_id") UUID messageId) {
}
