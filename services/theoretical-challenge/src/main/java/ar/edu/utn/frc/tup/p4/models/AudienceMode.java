package ar.edu.utn.frc.tup.p4.models;

/**
 * Etapa 1 de la audiencia: si un desafio es para todos o solo para una parte de la cohorte.
 *
 * <p>Sin reglas activas el desafio es {@link #ALL}. Con alguna regla, {@link #RESTRICTED}.</p>
 */
public enum AudienceMode {

    /** Sin reglas: el desafio es para todos los alumnos de la cohorte. */
    ALL,

    /** Con reglas: solo los alumnos de la audiencia (y los de sus grupos) pueden abrirlo. */
    RESTRICTED
}
