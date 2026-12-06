package com.utn.socialnotifications.chat.moderation.model;

/**
 * Category of a moderation dictionary term.
 */
public enum TermCategory {
    /**
     * Explicit forbidden term that results in local blockage.
     */
    EXPLICIT,

    /**
     * Suspect term that requires AI contextual evaluation.
     */
    SUSPECT
}
