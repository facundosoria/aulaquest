package com.utn.socialnotifications.notifications.iagovernance.service;

/**
 * Outcome of one run of the preventive calibration scan (G02 HU2/6, T03).
 *
 * @param reviewedCourses courses inside the window that still lacked an approved calibration.
 * @param raisedAlerts alerts actually persisted by this run.
 * @param skippedDuplicates alerts not raised because the recipient already had one with the same
 *     severity for the same course.
 */
@SuppressWarnings("PMD.CommentSize")
public record PreventiveScanSummary(int reviewedCourses, int raisedAlerts, int skippedDuplicates) {
}
