package com.utn.socialnotifications.notifications.iagovernance.model;

/**
 * Lifecycle status of a course, projected locally from the academic-calendar domain.
 *
 * <p>Only the values the preventive job needs are modelled; this service is not the owner of the
 * course lifecycle and never writes it from its own logic.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ProjectedCourseStatus {

    /** Course is still being prepared and has not started. */
    DRAFT,

    /** Course already started. */
    ACTIVE,

    /** Course finished. */
    CLOSED
}
