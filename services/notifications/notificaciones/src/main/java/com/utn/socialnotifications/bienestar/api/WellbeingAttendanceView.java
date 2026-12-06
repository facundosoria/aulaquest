package com.utn.socialnotifications.bienestar.api;

/**
 * Weekly attendance of the student.
 *
 * @param presentes weighted classes attended; a late mark may add half a class.
 * @param total classes given.
 * @param porcentaje attendance percentage.
 */
public record WellbeingAttendanceView(Double presentes, Integer total, Double porcentaje) {
}
