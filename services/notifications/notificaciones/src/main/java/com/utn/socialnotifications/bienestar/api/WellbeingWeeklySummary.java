package com.utn.socialnotifications.bienestar.api;

/**
 * Weekly summary shown next to the score.
 *
 * @param xpGanado experience earned in the last seven days; null without a baseline.
 * @param actividades challenge events counted in the current week.
 * @param asistencia weekly attendance; null until the courses integration lands.
 * @param variacionPuntaje score difference against seven days ago; null without a baseline.
 */
@SuppressWarnings("PMD.CommentSize")
public record WellbeingWeeklySummary(
        Integer xpGanado,
        Integer actividades,
        WellbeingAttendanceView asistencia,
        Integer variacionPuntaje) {
}
