package ar.edu.utn.frc.tup.p4.reporting.services;

import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;

import java.math.BigDecimal;
import java.util.List;

/**
 * Port calculating metric values for academic and satisfaction indicators (HU14).
 */
public interface AlertMetricCalculator {

    /**
     * Computes the current metric value for a specific indicator and course.
     *
     * @param indicator indicator type to compute
     * @param courseId course identifier
     * @return computed metric value, or null if insufficient data
     */
    BigDecimal computeMetric(AlertIndicator indicator, String courseId);

    /**
     * Computes the metric for an indicator, course and minimum sample.
     *
     * @param indicator indicator type to compute
     * @param courseId course identifier
     * @param minimumSample minimum sample size for CSAT anonymity
     * @return computed metric value, or null if insufficient data
     */
    BigDecimal computeMetric(AlertIndicator indicator, String courseId, int minimumSample);

    /**
     * Returns all distinct course identifiers registered in reporting models.
     *
     * @return list of distinct course IDs
     */
    List<String> getAvailableCourses();

}
