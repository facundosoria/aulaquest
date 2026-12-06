package ar.edu.utn.frc.tup.p4.services.courseBase;

import ar.edu.utn.frc.tup.p4.dtos.CourseErrorCodeDto;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 409 raised when a Course Base operation breaks a business rule. Carries the
 * reason so the API answers it in the code field instead of the generic CONFLICT.
 */
public class CourseBaseConflictException extends ResponseStatusException {

    private static final long serialVersionUID = 1L;

    /** Reason the operation was rejected. */
    private final CourseErrorCodeDto conflictCode;

    /**
     * Creates the exception.
     *
     * @param code reason the operation was rejected
     * @param message human readable detail
     */
    public CourseBaseConflictException(CourseErrorCodeDto code, String message) {
        super(HttpStatus.CONFLICT, message);
        this.conflictCode = code;
    }

    /**
     * Returns the reason the operation was rejected.
     *
     * @return the conflict code
     */
    public CourseErrorCodeDto getConflictCode() {
        return conflictCode;
    }
}
