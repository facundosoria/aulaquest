package ar.edu.utn.frc.tup.p4.security;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** CI-77/CI-78: distingue el rechazo del servicio o su firma de un rechazo por rol (HU18). */
public final class CallerDeniedException extends ResponseStatusException {

    /** Version del contrato de serializacion de la excepcion. */
    private static final long serialVersionUID = 1L;

    /**
     * Rechaza la identidad del servicio que llama.
     * @param reason mensaje publico del rechazo
     */
    public CallerDeniedException(final String reason) {
        super(HttpStatus.FORBIDDEN, reason);
    }

    /**
     * Rechaza una firma conservando la causa para el diagnostico interno.
     * @param reason mensaje publico del rechazo
     * @param cause causa del rechazo
     */
    public CallerDeniedException(final String reason, final Throwable cause) {
        super(HttpStatus.FORBIDDEN, reason, cause);
    }
}
