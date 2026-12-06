package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Thrown when the chest does not exist in the course, belongs to another
 * course or was deleted (404 chest-not-found, US-12002 CA5).
 */
public class ChestNotFoundException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for a chest looked up within a course.
     *
     * @param chestId requested chest
     * @param courseId course of the request
     */
    public ChestNotFoundException(Long chestId, String courseId) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.MARKET_CHEST_NOT_FOUND,
                params("chestId", chestId, "courseId", courseId),
                "El cofre " + chestId + " no existe en el curso " + courseId + ".");
    }
}
