package ar.edu.utn.frc.tup.p4.shared.error;

/**
 * Un usuario intenta acceder al progreso de un curso o alumno sin contar
 * con los permisos o asignaciones requeridas (G09-HU10).
 */
public class CourseAccessDeniedException extends RuntimeException {

    /** Id de serialización de la excepción. */
    private static final long serialVersionUID = 1L;

    /**
     * Crea la excepción de acceso denegado a curso con un detalle puntual.
     *
     * @param message motivo de la denegación
     */
    public CourseAccessDeniedException(String message) {
        super(message);
    }
}
