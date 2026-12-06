package ar.edu.utn.frc.tup.p4.models;

/**
 * A student of a cohort as Cursos lists it (US-9478).
 *
 * @param studentId identifier of the student
 * @param displayName name of the student, {@code null} when Cursos has none
 */
public record CohortStudent(String studentId, String displayName) {
}
