package com.utn.socialnotifications.notifications.model;

/**
 * Event types for user onboarding and profile reminder notifications.
 */
public enum ReminderEventType {

    /**
     * Pending interactive guided tour onboarding reminder.
     */
    PENDING_TOUR,

    /**
     * Incomplete mandatory user profile data reminder.
     */
    INCOMPLETE_PROFILE
}
