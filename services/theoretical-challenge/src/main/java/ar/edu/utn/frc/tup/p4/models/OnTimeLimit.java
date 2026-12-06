package ar.edu.utn.frc.tup.p4.models;

/**
 * HU102 - Que hace el motor (G09) con un intento teorico cuando vence su plazo ({@code closes_at}).
 *
 * <p>Es una configuracion del desafio, que vive en el motor ({@code settings.on_time_limit}); el
 * motor la manda al abrir el intento, tomada de la version del desafio con la que se abrio, y la
 * repite en {@code ATTEMPT_EXPIRED}. Con ella este servicio decide, sin esperar al evento, si el
 * alumno todavia puede entregar despues del plazo. Los valores son los del motor: son contrato.</p>
 */
public enum OnTimeLimit {

    /** El motor entrega el intento al vencer, con lo guardado hasta el plazo. Default de los teoricos nuevos. */
    SUBMIT,

    /** El intento sigue abierto y el alumno puede entregar tarde: el opt-in del profesor. */
    MARK_LATE,

    /** El motor cierra el intento sin entrega al vencer. */
    CLOSE
}
