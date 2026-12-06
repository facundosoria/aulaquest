package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Exception thrown when an instructor of a course, who can read it, attempts
 * to change its catalog without write access. It is deliberately not a
 * {@link ProfessorNotAssignedToCourseException}: the instructor does teach the
 * course.
 */
public class ProfessorReadOnlyException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with a descriptive error message.
     *
     * @param message explanatory error message
     */
    public ProfessorReadOnlyException(String message) {
        this(message, Map.of());
    }

    /**
     * Constructs the exception with a descriptive error message and the
     * message params (courseId).
     *
     * @param message explanatory error message
     * @param messageParams variable data of the message
     */
    public ProfessorReadOnlyException(String message, Map<String, Object> messageParams) {
        super(HttpStatus.FORBIDDEN, MarketErrorCode.MARKET_PROFESSOR_READ_ONLY, messageParams, message);
    }
}
