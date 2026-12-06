package com.utn.socialnotifications.notifications.stream;

/**
 * Bell events pushed to a connected client.
 */
public enum NotificationStreamEventType {

    /** A notification was stored for the user. */
    NOTIFICATION_RECEIVED,

    /** The text of an unread notification changed; the unread count does not. */
    NOTIFICATION_UPDATED,

    /** One notification changed from unread to read. */
    NOTIFICATION_READ,

    /** Every pending notification of the user was marked read. */
    ALL_NOTIFICATIONS_READ,

    /** Data behind a staff table changed; clients reload it. */
    RESOURCE_CHANGED
}
