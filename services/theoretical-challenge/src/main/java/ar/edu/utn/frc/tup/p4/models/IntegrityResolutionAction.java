package ar.edu.utn.frc.tup.p4.models;

/** HU116 - Lo que el profesor decide sobre una alerta de integridad. */
public enum IntegrityResolutionAction {

    /** Descarta la alerta: no cambia la nota. */
    DISMISS,

    /** Anula la pregunta alertada: su puntaje pasa a cero. */
    ANNUL_ITEM,

    /** Anula el intento: todas sus preguntas pasan a cero. */
    ANNUL_ATTEMPT
}
