package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/** Authoring rejection with fixed, content-free error detail. */
public class ReferenceSolutionException extends RuntimeException {
    /** Serialization compatibility identifier. */
    private static final long serialVersionUID = 1L;
    /** HTTP classification without a sensitive request body. */
    private final HttpStatus status;

    /**
     * Creates a safe authoring error.
     * @param httpStatus status classification
     * @param detail fixed diagnostic detail
     */
    public ReferenceSolutionException(HttpStatus httpStatus, String detail) {
        super(detail);
        this.status = httpStatus;
    }

    /**
     * Returns the classification.
     * @return HTTP status
     */
    public HttpStatus getStatus() {
        return status;
    }
}
