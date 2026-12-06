package ar.edu.utn.frc.tup.p4.models;

/**
 * HU74 - Como puede moverse el alumno entre las preguntas de un contenido, elegido por el profesor.
 *
 * <p>Vale en todos los modos de presentacion. Con {@link #FORWARD_ONLY} el servicio rechaza
 * cambiar o borrar una respuesta ya dada en el borrador: la regla la hace cumplir el back y no
 * el front, para que no dependa de que el cliente se porte bien.</p>
 */
public enum NavigationMode {

    /** El alumno puede volver sobre sus respuestas y cambiarlas. Es el de todo contenido anterior a HU74. */
    FREE,

    /** El alumno solo avanza: una respuesta dada ya no se puede cambiar ni borrar. */
    FORWARD_ONLY
}
