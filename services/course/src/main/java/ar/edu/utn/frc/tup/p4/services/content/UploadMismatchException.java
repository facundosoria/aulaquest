package ar.edu.utn.frc.tup.p4.services.content;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * A file whose stored object does not match the size or type declared when the
 * upload was registered. The row and the object are removed before throwing it,
 * and the transaction must commit that removal.
 */
final class UploadMismatchException extends ResponseStatusException {

    /** Serialization id; this exception is never serialized across processes. */
    private static final long serialVersionUID = 1L;

    /**
     * @param reason message returned to the caller
     */
    UploadMismatchException(String reason) {
        super(HttpStatus.BAD_REQUEST, reason);
    }
}
