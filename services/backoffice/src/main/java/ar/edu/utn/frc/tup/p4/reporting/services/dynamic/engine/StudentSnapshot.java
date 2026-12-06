package ar.edu.utn.frc.tup.p4.reporting.services.dynamic.engine;

import ar.edu.utn.frc.tup.p4.reporting.entities.RiskLevel;

/**
 * A student of the report population, as the read model sees it today.
 *
 * @param courseId course the student belongs to
 * @param studentId student identifier, never exposed in a report row
 * @param riskLevel current academic risk level of the student
 */
public record StudentSnapshot(String courseId, String studentId, RiskLevel riskLevel) {
}
