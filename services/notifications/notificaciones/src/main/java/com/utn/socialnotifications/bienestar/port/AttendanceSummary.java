package com.utn.socialnotifications.bienestar.port;

/**
 * Attendance summary of one student in one course for a date range.
 *
 * @param present sum of the status values of the counted classes; a late mark may add half a class.
 * @param total classes counted in the range.
 * @param percentage present over total, or null when the range has no classes.
 */
@SuppressWarnings("PMD.CommentSize")
public record AttendanceSummary(double present, int total, Double percentage) {
}
