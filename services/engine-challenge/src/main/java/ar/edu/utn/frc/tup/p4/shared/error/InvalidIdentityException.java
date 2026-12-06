package ar.edu.utn.frc.tup.p4.shared.error;

/**
 * El principal autenticado propagado por el Gateway no es un UUID de
 * usuario válido (G09-HU10).
 */
public class InvalidIdentityException extends RuntimeException {

    /** Id de serialización de la excepción. */
    private static final long serialVersionUID = 1L;

    /**
     * Crea la excepción de identidad inválida preservando la causa.
     *
     * @param cause fallo original de parseo del identificador
     */
    public InvalidIdentityException(Throwable cause) {
        super("La identidad del usuario autenticado no es válida", cause);
    }
}
