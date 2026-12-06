package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.web.server.ResponseStatusException;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Un rechazo con el codigo estable del contrato comun de errores (issue #93).
 *
 * <p>Es una {@link ResponseStatusException} para que el {@code message} siga saliendo exactamente
 * como antes ({@code campo: codigo; dato: valor}) mientras el front migra al {@code code}. El status
 * sale del codigo, asi que no hay dos lugares donde decidirlo.</p>
 */
public class TheoryException extends ResponseStatusException {

    /** Version del contrato de serializacion de la excepcion. */
    private static final long serialVersionUID = 1L;

    /** El codigo estable que lee el front. */
    private final TheoryErrorCode rejectionCode;

    /** Los datos variables del mensaje, con nombre en camelCase. */
    private final transient Map<String, Object> rejectionParams;

    /**
     * Crea el rechazo conservando la causa.
     *
     * @param theoryCode el codigo estable; de el sale el status
     * @param message    el {@code message} publico, con el formato que lee el front hoy
     * @param data       los datos variables, o vacio
     * @param cause     la causa, que queda solo en el log; puede ser {@code null}
     */
    public TheoryException(final TheoryErrorCode theoryCode, final String message, final Map<String, Object> data,
                           final Throwable cause) {
        super(theoryCode.status(), message, cause);
        this.rejectionCode = theoryCode;
        this.rejectionParams = Collections.unmodifiableMap(new LinkedHashMap<>(data));
    }

    /**
     * Crea el rechazo con datos variables.
     *
     * @param errorCode el codigo estable; de el sale el status
     * @param message   el {@code message} publico, con el formato que lee el front hoy
     * @param data      los datos variables, o vacio
     */
    public TheoryException(final TheoryErrorCode errorCode, final String message, final Map<String, Object> data) {
        this(errorCode, message, data, null);
    }

    /**
     * Un rechazo sin datos variables.
     *
     * @param errorCode el codigo estable
     * @param message   el {@code message} publico
     */
    public TheoryException(final TheoryErrorCode errorCode, final String message) {
        this(errorCode, message, Map.of(), null);
    }

    /**
     * Un rechazo sin datos variables que conserva la causa.
     *
     * @param errorCode el codigo estable
     * @param message   el {@code message} publico
     * @param cause     la causa
     */
    public TheoryException(final TheoryErrorCode errorCode, final String message, final Throwable cause) {
        this(errorCode, message, Map.of(), cause);
    }

    /**
     * El codigo estable.
     *
     * @return el codigo
     */
    public TheoryErrorCode code() {
        return rejectionCode;
    }

    /**
     * Los datos variables.
     *
     * @return los params, inmutables
     */
    public Map<String, Object> params() {
        return rejectionParams;
    }
}
