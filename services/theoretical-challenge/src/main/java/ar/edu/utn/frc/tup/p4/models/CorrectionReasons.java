package ar.edu.utn.frc.tup.p4.models;

/**
 * Motivo de un cambio de nota que el profesor no quiso explicar (D-J del plan de correcciones).
 *
 * <p>El profesor puede cambiar una nota sin escribir un motivo, pero el contrato con el motor exige un
 * {@code reason} no vacio, y el motor compara el texto en cada reentrega del mismo evento. Por eso el
 * texto de reemplazo es una constante unica: no depende de la hora, del idioma ni de quien cambia la nota.</p>
 */
public final class CorrectionReasons {

    /** Texto que se guarda y se envia al motor cuando el profesor no indica motivo. */
    public static final String DEFAULT_MANUAL_REASON = "Ajuste del docente sin motivo indicado";

    /**
     * Devuelve {@code null} cuando el motivo recibido solo contiene espacios.
     *
     * @param reason motivo recibido, posiblemente nulo o compuesto por espacios
     * @return el motivo original o {@code null} si falta
     */
    public static String blankToNull(final String reason) {
        return reason == null || reason.isBlank() ? null : reason;
    }

    /**
     * Devuelve el motivo del profesor sin los espacios de los bordes, o el texto estandar si no escribio nada.
     *
     * @param reason el motivo que llego del pedido; puede ser {@code null} o estar en blanco
     * @return un motivo no vacio, listo para la rectificacion
     */
    public static String orDefault(final String reason) {
        if (reason == null || reason.isBlank()) {
            return DEFAULT_MANUAL_REASON;
        }
        return reason.trim();
    }

    private CorrectionReasons() {
    }
}
