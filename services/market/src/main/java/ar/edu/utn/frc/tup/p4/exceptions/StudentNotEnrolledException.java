package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Thrown when student accesses a catalog
 * they are not enrolled in.
 */
public class StudentNotEnrolledException extends MarketException {

    /**
     * Serial version UID.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception with student and course identifiers.
     *
     * @param studentId identifier of the student
     * @param courseId identifier of the course
     */
    public StudentNotEnrolledException(String studentId, String courseId) {
        super(HttpStatus.FORBIDDEN, MarketErrorCode.MARKET_STUDENT_NOT_ENROLLED, params("courseId", courseId),
                String.format("El alumno con id '%s' no está matriculado en el curso '%s'.", studentId, courseId));
    }
}
