package com.utn.socialnotifications.chat.retention.service;

import com.utn.socialnotifications.chat.retention.dto.ChannelRetentionResponse;
import java.util.UUID;

/**
 * Service enforcing access control rules and audit tracing for retained academic channels (HU 5/2 - T06).
 */
@SuppressWarnings("PMD.CommentSize")
public interface RetentionAccessService {

    /**
     * Checks if a channel is under academic retention.
     *
     * @param channelId channel identifier.
     * @return true if the channel has a retention record.
     */
    boolean isChannelRetained(UUID channelId);

    /**
     * Validates that the caller is authorized to read the history of a retained channel (BR-01, BR-02)
     * and records an audit trace upon success (BR-03).
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param userRoles comma-separated roles of the caller.
     * @throws com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException if not authorized.
     */
    void validateAndAuditHistoryAccess(UUID channelId, UUID userId, String userRoles);

    /**
     * Gets the retention status and cycle dates for a channel, restricted to ADMIN and authorized course professors.
     *
     * @param channelId channel identifier.
     * @param userId caller identifier.
     * @param userRoles comma-separated roles of the caller.
     * @return retention status and dates.
     * @throws com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException if not authorized.
     * @throws com.utn.socialnotifications.chat.conversation.ConversationNotFoundException if channel not found.
     */
    ChannelRetentionResponse getRetentionStatus(UUID channelId, UUID userId, String userRoles);
}
