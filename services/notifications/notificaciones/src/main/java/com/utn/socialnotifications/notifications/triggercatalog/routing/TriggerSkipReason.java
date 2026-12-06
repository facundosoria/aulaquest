package com.utn.socialnotifications.notifications.triggercatalog.routing;

/**
 * Stable reason identifiers for skipped notification events (G02-T13).
 */
public enum TriggerSkipReason {

    /** The event type has no trigger configured in the catalog. */
    TRIGGER_NOT_FOUND,

    /** The trigger exists but is administratively disabled. */
    TRIGGER_INACTIVE
}
