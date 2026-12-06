package ar.edu.utn.frc.tup.p4.shared.error;

import java.util.List;
import org.springframework.http.HttpStatus;

/** Refused or unverifiable theoretical challenge archival. */
public class TheoreticalArchiveException extends AttemptBusinessException {
    private static final long serialVersionUID = 1L;
    /** Tema 04's refusal reasons. */
    private final List<String> reasons;

    /** Creates an archive failure.
     * @param code stable business code
     * @param status HTTP status
     * @param detail safe detail
     * @param refusalReasons Tema 04 refusal reasons
     * @param cause upstream failure, if any
     */
    public TheoreticalArchiveException(String code, HttpStatus status, String detail,
            List<String> refusalReasons, Throwable cause) {
        super(code, status, detail, cause);
        this.reasons = List.copyOf(refusalReasons);
    }

    /** @return immutable reasons */
    public List<String> getReasons() {
        return reasons;
    }
}
