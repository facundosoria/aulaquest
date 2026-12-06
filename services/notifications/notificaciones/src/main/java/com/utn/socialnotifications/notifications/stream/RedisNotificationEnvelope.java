package com.utn.socialnotifications.notifications.stream;

import java.util.UUID;

/**
 * Redis Pub/Sub envelope for cross-node notification fanout.
 *
 * @param nodeId publisher node id.
 * @param organizationId event organization.
 * @param userId recipient user id.
 * @param event notification event.
 */
public record RedisNotificationEnvelope(String nodeId, UUID organizationId, UUID userId,
                                        NotificationStreamEvent event) {
}
