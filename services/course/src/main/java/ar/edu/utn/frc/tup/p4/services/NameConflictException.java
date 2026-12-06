package ar.edu.utn.frc.tup.p4.services;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 409 raised when a name is already taken. Carries the reason so the API
 * answers it in the code field instead of the generic CONFLICT.
 */
public class NameConflictException extends ResponseStatusException {

    private static final long serialVersionUID = 1L;

    /** Which name is taken. */
    private final Code conflictCode;

    /**
     * Creates the exception.
     *
     * @param code which name is taken
     * @param message human readable detail
     */
    public NameConflictException(Code code, String message) {
        super(HttpStatus.CONFLICT, message);
        this.conflictCode = code;
    }

    /**
     * Returns which name is taken.
     *
     * @return the conflict code
     */
    public Code getConflictCode() {
        return conflictCode;
    }

    /** Names that must be unique, as answered in the code field. */
    public enum Code {
        /** Another active Course Base of the institution has the name. */
        COURSE_BASE_NAME_TAKEN,
        /** Another active Course Base of the institution has the short name. */
        COURSE_BASE_SHORT_NAME_TAKEN,
        /** Another active Course Cohort has the display name. */
        COURSE_COHORT_NAME_TAKEN
    }
}
