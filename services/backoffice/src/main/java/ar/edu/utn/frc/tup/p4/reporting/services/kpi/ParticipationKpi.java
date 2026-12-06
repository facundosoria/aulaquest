package ar.edu.utn.frc.tup.p4.reporting.services.kpi;

import java.math.BigDecimal;

/**
 * Participation metrics for a survey.
 *
 * @param eligible total eligible students
 * @param submissions students who submitted a response
 * @param ratePercent participation rate percentage rounded to 1 decimal
 */
public record ParticipationKpi(Integer eligible, Integer submissions, BigDecimal ratePercent) {
}
