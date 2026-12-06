package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Exception thrown when an operation is attempted on a course whose market
 * is disabled because its cohort is not active (US-7362).
 *
 * <p>Surfaced as HTTP 403 with RFC 9457 type
 * {@code https://tpi.utn.frc/errors/course-market-disabled} and
 * {@code error = "COURSE_MARKET_DISABLED"}.</p>
 */
public class CourseMarketDisabledException extends MarketException {

    /**
     * Rejection code exposed in the RFC 9457 problem detail error attribute.
     */
    public static final String CODE = "COURSE_MARKET_DISABLED";

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Identifier of the course whose market is disabled.
     */
    private final String courseId;

    /**
     * Constructs the exception with the course identifier and standard message.
     *
     * @param courseIdentifier identifier of the inactive course
     */
    public CourseMarketDisabledException(String courseIdentifier) {
        super(HttpStatus.FORBIDDEN, MarketErrorCode.MARKET_COURSE_DISABLED, params("courseId", courseIdentifier),
                "El Mercado del curso " + courseIdentifier + " no está habilitado: la cohorte no está activa. "
                + "No se puede ver el catálogo, publicar, editar ni comprar.");
        this.courseId = courseIdentifier;
    }

    /**
     * Returns the course identifier.
     *
     * @return course identifier
     */
    public String getCourseId() {
        return courseId;
    }
}
