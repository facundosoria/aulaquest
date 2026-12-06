package ar.edu.utn.frc.tup.p4.security;

import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

/** HU18-D3: rechazo de pertenencia que conserva el contrato HTTP y distingue la metrica. */
public final class OwnershipDeniedException extends ResponseStatusException {

    /** Version del contrato de serializacion de la excepcion. */
    private static final long serialVersionUID = 1L;

    /** El codigo estable del rechazo, o {@code null} para el generico de su status. */
    private final TheoryErrorCode rejectionCode;

    /**
     * Crea un rechazo por recurso ajeno.
     * @param reason mensaje publico del rechazo
     */
    public OwnershipDeniedException(final String reason) {
        super(HttpStatus.FORBIDDEN, reason);
        this.rejectionCode = null;
    }

    /**
     * Conserva el 404 de HU11 para no revelar la existencia de una pregunta ajena.
     * @param status estado publico del rechazo
     * @param reason mensaje publico del rechazo
     */
    public OwnershipDeniedException(final HttpStatus status, final String reason) {
        super(status, reason);
        this.rejectionCode = null;
    }

    /**
     * Issue #189: un recurso ajeno que tiene que salir con el mismo codigo que uno inexistente, como el intento
     * de otra organizacion ({@link TheoryErrorCode#THEORY_ATTEMPT_NOT_FOUND}).
     * @param code   el codigo estable; de el sale el status
     * @param reason mensaje publico del rechazo
     */
    public OwnershipDeniedException(final TheoryErrorCode code, final String reason) {
        super(code.status(), reason);
        this.rejectionCode = code;
    }

    /**
     * El codigo estable del rechazo, si tiene uno propio.
     * @return el codigo, o vacio para el generico de su status
     */
    public Optional<TheoryErrorCode> code() {
        return Optional.ofNullable(rejectionCode);
    }
}
