package com.utn.socialnotifications.notifications.triggercatalog.model;

/**
 * Operational status of a notification trigger catalog entry.
 *
 * <p>Values follow the catalog contract of the V6 migration
 * (ENUM {@code ACTIVO|INACTIVO}).
 */
public enum TriggerStatus {

    /** Trigger is active and may be referenced by the routing pipeline. */
    ACTIVO,

    /** Trigger is disabled; references to it must fail closed. */
    INACTIVO
}
