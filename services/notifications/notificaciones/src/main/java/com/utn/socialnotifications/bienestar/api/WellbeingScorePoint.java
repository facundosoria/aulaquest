package com.utn.socialnotifications.bienestar.api;

/**
 * One point of the score history.
 *
 * @param fecha day of the point, ISO-8601.
 * @param puntaje score of the day.
 * @param estado state of the day in lowercase.
 */
public record WellbeingScorePoint(String fecha, Integer puntaje, String estado) {
}
