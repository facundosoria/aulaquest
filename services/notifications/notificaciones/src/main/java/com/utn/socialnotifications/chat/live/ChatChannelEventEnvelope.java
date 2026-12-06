package com.utn.socialnotifications.chat.live;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.UUID;

/**
 * Event carried between replicas. The socket payload travels as JSON so a replica running another
 * build can still ignore unknown fields.
 *
 * @param schemaVersion payload version.
 * @param nodeId replica that published it.
 * @param channelId channel the event belongs to.
 * @param event serialized event payload.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatChannelEventEnvelope(int schemaVersion, String nodeId, UUID channelId, JsonNode event) {
}
