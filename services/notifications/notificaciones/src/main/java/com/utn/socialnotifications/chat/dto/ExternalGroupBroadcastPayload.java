package com.utn.socialnotifications.chat.dto;

import java.util.List;
import java.util.UUID;

/**
 * One professor message published to a course group.
 *
 * @param courseId course the group belongs to.
 * @param roomId chat room that produced the message.
 * @param body message text.
 * @param channels TELEGRAM and DISCORD, only the ones the professor named.
 */
public record ExternalGroupBroadcastPayload(
        UUID courseId,
        UUID roomId,
        String body,
        List<String> channels
) {
}
