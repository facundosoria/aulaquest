package ar.edu.utn.frc.tup.p4.models;

/**
 * HU54 - Que origino una rectificacion (contrato G04-Motor v0.4, §4.3). El evento es el mismo
 * en los dos casos; el origen queda en el asiento para explicar el cambio.
 *
 * <p>Los valores validos los guarda la tabla {@code rectification_origin} (HU116, CONTRIBUTING §8),
 * no un CHECK: sumar un origen es una migracion aditiva.</p>
 */
public enum RectificationOrigin {

    /** HU53: el recalculo por un cambio de criterio. */
    RECALCULATION,

    /** HU34: un profesor modifico el puntaje de una pregunta abierta. */
    MANUAL_UPDATE,

    /** HU116: el profesor anulo una pregunta o un intento por una alerta de integridad. */
    INTEGRITY,

    /** D-H: el profesor fijo la nota total del intento, por encima o por debajo de lo que dan las respuestas. */
    TOTAL_ADJUSTMENT
}
