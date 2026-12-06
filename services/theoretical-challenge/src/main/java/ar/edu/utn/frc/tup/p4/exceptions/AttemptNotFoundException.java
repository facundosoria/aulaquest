package ar.edu.utn.frc.tup.p4.exceptions;

/**
 * Issue #189: el 404 de un intento que no existe, con su codigo propio {@link TheoryErrorCode#THEORY_ATTEMPT_NOT_FOUND}.
 *
 * <p>Es el unico lugar que arma ese rechazo, asi que el mensaje y el codigo viajan siempre juntos: el mismo
 * cuerpo para un intento inexistente y para uno de otra organizacion (HU112), en cualquier ruta del intento.</p>
 */
public final class AttemptNotFoundException extends TheoryException {

    /** El mensaje publico de un intento inexistente. */
    public static final String MESSAGE = "no existe el intento";

    /** Version del contrato de serializacion de la excepcion. */
    private static final long serialVersionUID = 1L;

    /** Crea el rechazo de un intento inexistente. */
    public AttemptNotFoundException() {
        super(TheoryErrorCode.THEORY_ATTEMPT_NOT_FOUND, MESSAGE);
    }
}
