package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates that Roadmap could not provide an eligibility decision. */
public class RoadmapUnavailableException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates an unavailable dependency error. */
    public RoadmapUnavailableException() {
        super("ROADMAP_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                "Roadmap eligibility service is unavailable");
    }

    /** Creates an unavailable dependency error with its cause.
     * @param cause underlying client failure
     */
    public RoadmapUnavailableException(Throwable cause) {
        super("ROADMAP_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                "Roadmap eligibility service is unavailable", cause);
    }
}
