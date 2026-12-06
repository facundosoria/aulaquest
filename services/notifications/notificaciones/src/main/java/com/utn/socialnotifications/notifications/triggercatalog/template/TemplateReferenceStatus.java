package com.utn.socialnotifications.notifications.triggercatalog.template;

/**
 * Availability of a notification template referenced by a trigger. Every status other than
 * {@link #AVAILABLE} is sent as {@code params.reason} of {@code NOTIFICATIONS_INVALID_TEMPLATE_REFERENCE}.
 */
@SuppressWarnings("PMD.CommentSize")
public enum TemplateReferenceStatus {

    /** The template has an approved version. */
    AVAILABLE,

    /** No version of the template exists. */
    NOT_FOUND,

    /** The template only has draft versions. */
    NOT_APPROVED,

    /** Every version of the template is deprecated. */
    NOT_ACTIVE;

    /**
     * Returns whether the reference resolves to a usable template.
     *
     * <p>Only {@link #AVAILABLE} maps to usable; every other status fails closed.
     *
     * @return true only when the template is available.
     */
    public boolean isAvailable() {
        return this == AVAILABLE;
    }
}
