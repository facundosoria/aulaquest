package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.web.client.RestClientException;

/**
 * HU23: Cursos respondio 200, pero lo que dijo no sirve para contestar la pregunta.
 *
 * <p>Pasa cuando el cuerpo viene vacio o habla de otra cohorte. Jackson no lo detecta porque el JSON es
 * valido, pero confirmar algo con esa respuesta seria suponer. {@link CoursesFailureReason} lo clasifica
 * como {@code invalid_response}, igual que un JSON roto: 503 y nunca un "si".</p>
 */
public final class InvalidCoursesResponseException extends RestClientException {

    /** Version del contrato de serializacion de la excepcion. */
    private static final long serialVersionUID = 1L;

    /**
     * Crea la falla.
     *
     * @param message que tenia de malo la respuesta, sin ids
     */
    public InvalidCoursesResponseException(final String message) {
        super(message);
    }
}
