package com.utn.socialnotifications.bienestar.engine;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Normalized inputs of one calculation, already extracted from the signal store.
 *
 * <p>Every value may be unknown (null or empty): the engine excludes what it cannot calculate
 * instead of inventing it.</p>
 *
 * @param mandatoryCompleted mandatory challenges completed; null when unknown.
 * @param mandatoryAvailable mandatory challenges available today; null when unknown.
 * @param xpRecent recent experience; null when unknown.
 * @param percentile course percentile; null when the course is small or the data is unknown.
 * @param xpMedianCourse median experience of the course; null when unknown.
 * @param livesCurrent lives available right now; null when unknown.
 * @param livesMax lives ceiling; null when unknown.
 * @param aiScores tutor usage scores with status emitted or modified, newest first.
 * @param activeWeekStarts Mondays of the weeks with at least one attempt or delivery.
 * @param enrolledOn day the student joined the course; null when unknown.
 * @param currentWeekStart Monday of the week in progress.
 */
@SuppressWarnings("PMD.CommentSize")
public record CalculationInput(
        Integer mandatoryCompleted,
        Integer mandatoryAvailable,
        Integer xpRecent,
        Integer percentile,
        Integer xpMedianCourse,
        Integer livesCurrent,
        Integer livesMax,
        List<Integer> aiScores,
        List<LocalDate> activeWeekStarts,
        LocalDate enrolledOn,
        LocalDate currentWeekStart) {

    /**
     * Validates and copies the input.
     *
     * @param mandatoryCompleted mandatory challenges completed.
     * @param mandatoryAvailable mandatory challenges available.
     * @param xpRecent recent experience.
     * @param percentile course percentile.
     * @param xpMedianCourse course median experience.
     * @param livesCurrent current lives.
     * @param livesMax lives ceiling.
     * @param aiScores recent AI scores.
     * @param activeWeekStarts active week Mondays.
     * @param enrolledOn enrollment day.
     * @param currentWeekStart Monday of the current week.
     */
    public CalculationInput {
        aiScores = List.copyOf(Objects.requireNonNull(aiScores, "aiScores must not be null"));
        activeWeekStarts = List.copyOf(Objects.requireNonNull(activeWeekStarts, "activeWeekStarts must not be null"));
        Objects.requireNonNull(currentWeekStart, "currentWeekStart must not be null");
    }
}
