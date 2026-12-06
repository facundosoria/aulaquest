package com.utn.socialnotifications.notifications.iagovernance.dto;

import com.utn.socialnotifications.notifications.iagovernance.model.DeviationMeasurement;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.util.Map;
import java.util.UUID;

/**
 * Result reported by the periodic re-calibration of a course (G02 HU2/6, RF-IA-32).
 *
 * <p>Matches the {@code POST /api/notifications/internal/ia/recalibration-result} contract declared
 * by the story. The measurement is stored as reported; deciding whether it crosses the tolerance of
 * PAR-14 belongs to the deviation processor, not to the projection.
 *
 * <p>{@code dimensionDeviations} is optional so a caller that only computes the average keeps
 * working, but without it only the first half of PAR-14 can be checked: the per-dimension cap needs
 * the per-dimension numbers. Values keep the sign the evaluator measured and are compared in
 * absolute value, because PAR-14 writes the cap as ±10 points.
 *
 * @param courseId affected course.
 * @param deviationMetric average deviation over the final score, in points of the 0-100 scale.
 * @param dimensionDeviations deviation of each evaluated dimension, signed; may be absent.
 */
@SuppressWarnings("PMD.CommentSize")
public record RecalibrationResultRequest(
        @NotNull UUID courseId,
        @NotNull @PositiveOrZero Double deviationMetric,
        Map<String, Double> dimensionDeviations) {

    /**
     * Maps the request to the measurement the processor evaluates.
     *
     * @return the reported run.
     */
    public DeviationMeasurement toMeasurement() {
        return new DeviationMeasurement(deviationMetric, dimensionDeviations);
    }
}
