package com.utn.socialnotifications.notifications.triggercatalog.model;

/**
 * Business rules for trigger catalog identifiers.
 */
public final class TriggerSpecs {

    /** Accepted trigger id charset: uppercase letters, digits and underscores. */
    public static final String TRIGGER_ID_PATTERN = "[A-Z0-9_]+";

    private TriggerSpecs() {
        // Utility class: static rules only.
    }

    /**
     * Returns whether the given trigger id follows the catalog charset.
     *
     * @param triggerId trigger id to validate.
     * @return true when the id matches {@code [A-Z0-9_]+}, false otherwise.
     */
    public static boolean isValidTriggerId(final String triggerId) {
        return triggerId != null && triggerId.matches(TRIGGER_ID_PATTERN);
    }
}
