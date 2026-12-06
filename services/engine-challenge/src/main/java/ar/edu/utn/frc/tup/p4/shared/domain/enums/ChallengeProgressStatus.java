package ar.edu.utn.frc.tup.p4.shared.domain.enums;

/**
 * Estado de progreso de un alumno en un desafio especifico.
 */
public enum ChallengeProgressStatus {
    /** El alumno no ha iniciado ningun intento en este desafio. */
    NOT_STARTED,
    /** El alumno tiene un intento abierto o en evaluacion. */
    IN_PROGRESS,
    /** El alumno alcanzo el umbral de aprobacion en al menos un intento. */
    COMPLETED,
    /** El alumno agoto todos los intentos disponibles sin alcanzar la aprobacion. */
    FAILED
}
