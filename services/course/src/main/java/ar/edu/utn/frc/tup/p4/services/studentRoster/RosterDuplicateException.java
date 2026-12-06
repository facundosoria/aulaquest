package ar.edu.utn.frc.tup.p4.services.studentRoster;

import org.springframework.http.HttpStatus;

/**
 * A roster entry refused because its email is already listed in the cohort. It
 * carries the cause so the constraint violation that rejected a concurrent
 * insert is not lost.
 */
public class RosterDuplicateException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message message reported to the caller
     * @param cause violation that rejected the insert, may be null
     */
    public RosterDuplicateException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Status the caller reads, the same a duplicate CSV row gets.
     *
     * @return the bad request status
     */
    public HttpStatus status() {
        return HttpStatus.BAD_REQUEST;
    }
}
