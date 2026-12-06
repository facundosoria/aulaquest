package com.utn.socialnotifications.chat.live;

import java.util.UUID;

/**
 * What one replica tells the others when it stores a message.
 *
 * <p>Identifiers only, never the text: Redis is reachable by anything
 * that can watch its traffic, and a replica that needs the body reads
 * it from its own database. The version is first so a replica running
 * another build can drop a payload it does not understand instead of
 * failing to read it.</p>
 *
 * @param schemaVersion version of this payload.
 * @param nodeId replica that published it, to ignore its own echo.
 * @param channelId channel the message belongs to.
 * @param messageId message identifier.
 */
@SuppressWarnings("PMD.CommentSize")
public record ChatFanoutEnvelope(int schemaVersion, String nodeId, UUID channelId, UUID messageId) {
}
