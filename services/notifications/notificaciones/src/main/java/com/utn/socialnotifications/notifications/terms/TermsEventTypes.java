package com.utn.socialnotifications.notifications.terms;

import java.util.Set;

/**
 * Terms and Conditions event types published by tpi-users on {@code users.events} (issue #223).
 */
@SuppressWarnings("PMD.CommentSize")
public final class TermsEventTypes {

    /** A version was scheduled and is not in force yet. */
    public static final String SCHEDULED = "TERMS_VERSION_SCHEDULED";

    /** A scheduled version was cancelled before it came into force. */
    public static final String SCHEDULE_CANCELLED = "TERMS_VERSION_SCHEDULE_CANCELLED";

    /** A version came into force. */
    public static final String PUBLISHED = "TERMS_VERSION_PUBLISHED";

    /** The enforcement date of the active version was reached. */
    public static final String ENFORCEMENT_REACHED = "TERMS_VERSION_ENFORCEMENT_REACHED";

    /** Template key of a published version that must be accepted before its enforcement date. */
    public static final String PUBLISHED_REQUIRES_APPROVAL = "TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL";

    /** Every terms event type handled by notifications. */
    public static final Set<String> ALL = Set.of(SCHEDULED, SCHEDULE_CANCELLED, PUBLISHED, ENFORCEMENT_REACHED);

    private TermsEventTypes() {
    }
}
