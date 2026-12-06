package ar.edu.utn.frc.tup.p4.shared.error;

import org.springframework.http.HttpStatus;

/** Indicates that Roadmap could not find the requested course or node. */
public class RoadmapResourceNotFoundException extends AttemptBusinessException {

    private static final long serialVersionUID = 1L;

    /** Creates a not-found error preserving the downstream response.
     * @param cause downstream 404 response
     */
    public RoadmapResourceNotFoundException(Throwable cause) {
        super("ROADMAP_RESOURCE_NOT_FOUND", HttpStatus.NOT_FOUND,
                "The requested Roadmap course or node was not found", cause);
    }
}
