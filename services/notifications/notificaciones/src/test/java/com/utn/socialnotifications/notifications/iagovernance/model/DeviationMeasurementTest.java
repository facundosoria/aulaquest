package com.utn.socialnotifications.notifications.iagovernance.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Pins down PAR-14 as the two conditions it is: an average within 5 points of the final score and
 * no single dimension beyond ±10.
 */
class DeviationMeasurementTest {

    @Test
    void anAverageInsideToleranceWithNoDimensionsIsCalibrated() {
        assertFalse(DeviationMeasurement.ofAverage(4.9).exceeds(5.0, 10.0));
    }

    @Test
    void anAverageAboveToleranceBreaksCalibration() {
        assertTrue(DeviationMeasurement.ofAverage(5.1).exceeds(5.0, 10.0));
    }

    @Test
    void anAverageExactlyAtToleranceIsStillCalibrated() {
        assertFalse(DeviationMeasurement.ofAverage(5.0).exceeds(5.0, 10.0));
    }

    @Test
    void oneDimensionBeyondTheCapBreaksCalibrationOnItsOwn() {
        DeviationMeasurement measurement = new DeviationMeasurement(1.0, Map.of("claridad", 10.5));

        assertTrue(measurement.exceeds(5.0, 10.0));
        assertEquals("claridad", measurement.worstDimension(10.0));
    }

    @Test
    void theSignOfADimensionDoesNotMatter() {
        // PAR-14 writes the cap as ±10 points: scoring below the human reference is as bad as above.
        DeviationMeasurement measurement = new DeviationMeasurement(1.0, Map.of("correctitud", -14.0));

        assertTrue(measurement.exceeds(5.0, 10.0));
        assertEquals("correctitud", measurement.worstDimension(10.0));
    }

    @Test
    void namesTheWorstDimensionWhenSeveralBreakTheCap() {
        DeviationMeasurement measurement = new DeviationMeasurement(1.0,
                Map.of("claridad", 11.0, "correctitud", -18.0, "estilo", 2.0));

        assertEquals("correctitud", measurement.worstDimension(10.0));
    }

    @Test
    void namesNoDimensionWhenEveryOneIsInsideTheCap() {
        DeviationMeasurement measurement = new DeviationMeasurement(1.0,
                Map.of("claridad", 9.9, "correctitud", -10.0));

        assertNull(measurement.worstDimension(10.0));
        assertFalse(measurement.exceeds(5.0, 10.0));
    }

    @Test
    void theReasonNamesBothHalvesWhenBothBreak() {
        DeviationMeasurement measurement = new DeviationMeasurement(7.5, Map.of("claridad", 12.0));

        String reason = measurement.breachReason(5.0, 10.0);

        assertTrue(reason.contains("average deviation 7.50 exceeds 5.00"), reason);
        assertTrue(reason.contains("claridad"), reason);
    }

    @Test
    void theReasonIsEmptyForACalibratedRun() {
        assertEquals("", DeviationMeasurement.ofAverage(2.0).breachReason(5.0, 10.0));
    }

    @Test
    void aRunWithoutDimensionsReportsAnEmptyMap() {
        assertEquals(Map.of(), new DeviationMeasurement(2.0, null).dimensionDeviations());
    }

    @Test
    void dimensionsReportedWithoutANumberAreDropped() {
        // A null value would make the defensive copy blow up, and guessing a value would be worse.
        Map<String, Double> reported = new HashMap<>();
        reported.put("claridad", 12.0);
        reported.put("correctitud", null);

        DeviationMeasurement measurement = new DeviationMeasurement(2.0, reported);

        assertEquals(Map.of("claridad", 12.0), measurement.dimensionDeviations());
    }

    @Test
    void refusesANegativeAverage() {
        // The average is persisted in a column the database constrains to non-negative values.
        assertThrows(IllegalArgumentException.class, () -> DeviationMeasurement.ofAverage(-0.1));
    }

    @Test
    void theReportedDimensionsCannotBeChangedAfterwards() {
        Map<String, Double> reported = new HashMap<>();
        reported.put("claridad", 1.0);
        DeviationMeasurement measurement = new DeviationMeasurement(2.0, reported);

        reported.put("claridad", 99.0);

        assertEquals(1.0, measurement.dimensionDeviations().get("claridad"));
    }
}
