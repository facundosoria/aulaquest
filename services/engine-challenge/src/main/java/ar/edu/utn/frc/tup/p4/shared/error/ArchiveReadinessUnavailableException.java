package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Archive readiness cannot be determined when persistence is unavailable. */
public class ArchiveReadinessUnavailableException extends AttemptBusinessException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /** Preserves the infrastructure failure without exposing it to Cursos.
     * @param cause persistence failure
     */
    public ArchiveReadinessUnavailableException(Throwable cause) {
        super("ARCHIVE_READINESS_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                "Course archive readiness is temporarily unavailable.", cause);
    }
}
