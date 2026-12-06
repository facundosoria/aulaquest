package ar.edu.utn.frc.tup.p4.models;

/**
 * HU23: el rol de un usuario en una cohorte, tal como lo devuelve el Tema 02 (Cursos).
 *
 * <p>Son los valores de {@code MembershipRoleDto} en {@code tpi-course} ({@code develop}, {@code 25b876f}).
 * Un valor que no esta aca hace que la respuesta no se pueda leer: es un 503 por
 * {@code invalid_response}, nunca un "si" por defecto.</p>
 */
public enum CohortRole {

    /** Alumno con la inscripcion validada y activa. */
    STUDENT,
    /** Profesor asignado a la cohorte, con escritura. */
    PROFESSOR,
    /** Profesor asignado a la cohorte, solo lectura. */
    PROFESSOR_READ_ONLY,
    /** Gestor de la cohorte. */
    GESTOR
}
