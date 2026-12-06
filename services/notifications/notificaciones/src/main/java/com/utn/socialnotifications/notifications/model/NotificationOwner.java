package com.utn.socialnotifications.notifications.model;

import java.util.UUID;

/** Recipient identity and organization that own a notification.
 *
 * @param userId recipient account identifier.
 * @param organizationId recipient organization identifier.
 */
public record NotificationOwner(UUID userId, UUID organizationId) { }
