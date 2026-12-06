package com.utn.socialnotifications.notifications.templates.model;

import java.util.Map;
import java.util.Set;

/**
 * Lifecycle status of a notification template and the transitions allowed
 * between them: BORRADOR -> APROBADA -> DEPRECADA (BR-05, BR-06, G02-T01).
 */
public enum TemplateStatus {

    /** Draft: editable, cannot be used to render notifications. */
    BORRADOR,

    /** Approved: the only usable status. Editing it creates a new draft. */
    APROBADA,

    /** Deprecated: terminal status, neither usable nor editable. */
    DEPRECADA;

    /** Allowed transitions from each status. */
    private static final Map<TemplateStatus, Set<TemplateStatus>> ALLOWED_TRANSITIONS = Map.of(
            BORRADOR, Set.of(APROBADA),
            APROBADA, Set.of(DEPRECADA),
            DEPRECADA, Set.of());

    /**
     * Indicates whether this status can transition to the given target.
     *
     * @param target status to reach.
     * @return true when the transition is allowed.
     */
    public boolean canTransitionTo(final TemplateStatus target) {
        return ALLOWED_TRANSITIONS.getOrDefault(this, Set.of()).contains(target);
    }
}
