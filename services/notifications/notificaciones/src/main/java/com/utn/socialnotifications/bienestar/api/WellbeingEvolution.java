package com.utn.socialnotifications.bienestar.api;

import java.util.List;

/**
 * Seven-day score history.
 *
 * @param dias points ordered from oldest to newest.
 * @param variacion score difference between the first and the last point.
 * @param variacionPorcentual percentage difference between the first and the last point.
 */
@SuppressWarnings("PMD.CommentSize")
public record WellbeingEvolution(
        List<WellbeingScorePoint> dias,
        Integer variacion,
        Integer variacionPorcentual) {
}
