package ar.edu.utn.frc.tup.p4.models;

/**
 * HU122 - En que punto esta la apelacion de una pregunta abierta.
 *
 * <p>Los valores son los de la tabla de referencia {@code teoricos.appeal_statuses}: sumar uno aca obliga
 * a sumarlo con un {@code INSERT} en una migracion nueva.</p>
 */
public enum AppealStatus {

    /** El alumno apelo y el docente todavia no resolvio. */
    PENDING,

    /** El docente mantuvo la nota. */
    UPHELD,

    /** El docente cambio la nota; la nueva viaja por HU34 y HU54. */
    MODIFIED
}
