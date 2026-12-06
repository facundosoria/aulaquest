package com.utn.socialnotifications.notifications.externalgroup;

/**
 * Tells the students of a course that one of its groups has a new invite.
 */
@FunctionalInterface
public interface ExternalInvitationAnnouncer {

    /** Announces nothing; for the constructors that tests use. */
    ExternalInvitationAnnouncer NONE = (group, before) -> { };

    /**
     * Rings the bell of the students for every group whose invite changed.
     *
     * @param group course groups after the change.
     * @param before public view before the change; a paused group had no invites.
     */
    void announce(CourseExternalGroup group, ExternalGroupView before);
}
