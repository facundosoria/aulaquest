package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a request that needs the caller's organization carries no valid
 * {@code X-Organization-Id}. It answers the same {@code 404 route-not-found}
 * as an unknown route, so the response does not reveal that the route exists,
 * and Mercado never assumes an organization for the caller.
 */
public class OrganizationContextMissingException extends MarketException {

    /**
     * Detail shared with the unknown-route answer.
     */
    public static final String DETAIL = "La ruta solicitada no existe.";

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Builds the exception with the unknown-route detail.
     */
    public OrganizationContextMissingException() {
        this(null);
    }

    /**
     * Builds the exception for a header value that could not be parsed.
     *
     * @param cause the parsing failure, may be null
     */
    public OrganizationContextMissingException(Throwable cause) {
        super(HttpStatus.NOT_FOUND, MarketErrorCode.ROUTE_NOT_FOUND, Map.of(), DETAIL, cause);
    }
}
