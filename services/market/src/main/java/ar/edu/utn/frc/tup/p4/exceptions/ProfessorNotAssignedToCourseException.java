package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Exception thrown when a user attempts to manage a course catalog
 * without being an assigned instructor of that course.
 */
public class ProfessorNotAssignedToCourseException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public ProfessorNotAssignedToCourseException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (courseId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public ProfessorNotAssignedToCourseException(String message, Map<String, Object> messageParams) {
        super(HttpStatus.FORBIDDEN, MarketErrorCode.MARKET_PROFESSOR_NOT_ASSIGNED, messageParams, message);
    }
}
