package com.utn.socialnotifications.chat.moderation.model;

/**
 * How serious a moderation incident is.
 *
 * <p>These are the values the moderation contract with G03 defines, so the verdict that arrives in
 * a {@code MODERATION_DECISION_RESOLVED} event is stored exactly as it was received. They used to
 * be the Spanish {@code BAJA}, {@code MEDIA} and {@code ALTA}, written as a free string: every
 * verdict crossing the boundary had to be translated, and nothing stopped a typo from being
 * persisted as a severity nobody could filter on.</p>
 */
@SuppressWarnings("PMD.CommentSize")
public enum ModerationSeverity {

    /** Low. */
    LOW,

    /** Medium. */
    MEDIUM,

    /** High. Triggers the immediate alert to the teacher and the admin. */
    HIGH
}
