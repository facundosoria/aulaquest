package com.utn.socialnotifications.chat.roster;

/**
 * Phase of one student in one cohort, as chat stored it.
 */
public enum RosterPhase {

    /** The cohort still legitimizes a student pair. */
    ACTIVE,

    /** The cohort was archived. */
    ARCHIVED,

    /** The cohort was disabled. */
    DISABLED
}
