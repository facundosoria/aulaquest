package ar.edu.utn.frc.tup.p4.services.attendance;

import java.util.UUID;

/**
 * Asks to check which students of a cohort are on absence alert. It is
 * published inside the transaction that changed the attendance and handled
 * once that transaction commits.
 *
 * @param courseCohortId Course Cohort identifier
 */
public record AbsenceReevaluationRequested(UUID courseCohortId) {
}
