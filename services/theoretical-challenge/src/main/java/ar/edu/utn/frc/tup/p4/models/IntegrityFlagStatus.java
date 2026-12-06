package ar.edu.utn.frc.tup.p4.models;

/** Estados persistidos de alertas, ampliables por HU116 y HU117. */
public enum IntegrityFlagStatus {
    /** Alerta abierta pendiente de revisión. */
    OPEN,
    /** El alumno fue contactado por la alerta. */
    CONTACTED,
    /** La alerta fue descartada. */
    DISMISSED,
    /** La alerta fue confirmada por revisión humana. */
    CONFIRMED
}
