package com.utn.socialnotifications.notifications.iagovernance.model;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * One run of the periodic re-calibration, measured against PAR-14 (G02 HU2/6).
 *
 * <p>PAR-14 states the tolerance as two conditions that must both hold: the average deviation over
 * the final score stays within 5 points, <b>and</b> no single evaluated dimension deviates by more
 * than 10 points. A run whose average is healthy can still break calibration because one dimension
 * is far off, which is exactly the case a single-number check misses.
 *
 * <p>The average is carried as a magnitude, because it is persisted in a column the database
 * constrains to non-negative values. Per-dimension deviations keep their sign as the evaluator
 * reported it and are compared in absolute value, since PAR-14 writes them as ±10: a dimension
 * scoring 12 points below the human reference breaks the cap just as one scoring 12 above.
 *
 * @param averageDeviation average deviation over the final score, in points of the 0-100 scale.
 * @param dimensionDeviations deviation per evaluated dimension, signed; empty when the evaluator
 *     reported only the average.
 */
// PMD reads the normalising assignment of a compact canonical constructor as dead code: in a
// record that assignment IS the field write, and the long form is rejected by the compiler because
// a canonical constructor must keep the component names, which Checkstyle then reads as hiding.
@SuppressWarnings({"PMD.CommentSize", "PMD.UnusedAssignment"})
public record DeviationMeasurement(double averageDeviation, Map<String, Double> dimensionDeviations) {

    /**
     * Validates the measurement and takes a defensive copy of the per-dimension values.
     *
     * @param averageDeviation average deviation.
     * @param dimensionDeviations deviation per dimension.
     */
    public DeviationMeasurement {
        if (averageDeviation < 0) {
            throw new IllegalArgumentException("averageDeviation must not be negative");
        }
        dimensionDeviations = dimensionDeviations == null
                ? Map.of()
                : Map.copyOf(withoutMissingValues(dimensionDeviations));
    }

    /**
     * Builds a measurement that reports only the average, as the HTTP contract of the story does.
     *
     * @param averageDeviation average deviation.
     * @return the measurement.
     */
    public static DeviationMeasurement ofAverage(final double averageDeviation) {
        return new DeviationMeasurement(averageDeviation, Map.of());
    }

    /**
     * Tells whether this run breaks either half of PAR-14.
     *
     * @param averageThreshold tolerated average deviation.
     * @param dimensionThreshold tolerated per-dimension deviation.
     * @return true when the run is out of tolerance.
     */
    public boolean exceeds(final double averageThreshold, final double dimensionThreshold) {
        return averageDeviation > averageThreshold || worstDimension(dimensionThreshold) != null;
    }

    /**
     * Names the dimension that breaks the per-dimension cap, for the log and the alert reason.
     *
     * @param dimensionThreshold tolerated per-dimension deviation.
     * @return the offending dimension, or null when every dimension is inside the cap.
     */
    public String worstDimension(final double dimensionThreshold) {
        String worst = null;
        double worstValue = dimensionThreshold;
        for (Map.Entry<String, Double> dimension : dimensionDeviations.entrySet()) {
            double magnitude = Math.abs(dimension.getValue());
            if (magnitude > worstValue) {
                worst = dimension.getKey();
                worstValue = magnitude;
            }
        }
        return worst;
    }

    /**
     * Explains which half of PAR-14 the run broke, so the log says why an alert was raised.
     *
     * @param averageThreshold tolerated average deviation.
     * @param dimensionThreshold tolerated per-dimension deviation.
     * @return a human-readable reason, empty when the run is inside tolerance.
     */
    public String breachReason(final double averageThreshold, final double dimensionThreshold) {
        StringBuilder reason = new StringBuilder();
        if (averageDeviation > averageThreshold) {
            reason.append(String.format(Locale.ROOT, "average deviation %.2f exceeds %.2f",
                    averageDeviation, averageThreshold));
        }
        String worst = worstDimension(dimensionThreshold);
        if (worst != null) {
            if (!reason.isEmpty()) {
                reason.append("; ");
            }
            reason.append(String.format(Locale.ROOT, "dimension '%s' deviates %.2f, beyond %.2f",
                    worst, dimensionDeviations.get(worst), dimensionThreshold));
        }
        return reason.toString();
    }

    /**
     * Drops dimensions the evaluator reported without a value, which {@link Map#copyOf} rejects.
     *
     * @param reported dimensions as reported.
     * @return the dimensions that carry a value.
     */
    private static Map<String, Double> withoutMissingValues(final Map<String, Double> reported) {
        Map<String, Double> measured = new LinkedHashMap<>();
        for (Map.Entry<String, Double> dimension : reported.entrySet()) {
            if (dimension.getKey() != null && dimension.getValue() != null) {
                measured.put(dimension.getKey(), dimension.getValue());
            }
        }
        return measured;
    }
}
