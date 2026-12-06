package com.utn.socialnotifications.bienestar.port;

/**
 * Point-in-time lives account of one student in one course.
 *
 * @param currentLives current lives; null when Accounting did not report them.
 * @param neverLostALife true while the student never lost a life in the course.
 * @param totalLivesLost lives lost during the whole course.
 */
public record AccountingAccountSnapshot(
        Integer currentLives,
        Boolean neverLostALife,
        Integer totalLivesLost) {
}
