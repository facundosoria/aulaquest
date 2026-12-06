package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a service calls a tenant route without {@code X-Organization-Id}:
 * its token carries no organization, and Mercado never assumes one. Answered
 * {@code 403 organization-required}. A person without the header keeps the
 * {@link OrganizationContextMissingException} answer.
 */
public class OrganizationRequiredException extends MarketException {

    /**
     * Detail of the answer.
     */
    public static final String DETAIL = "La llamada de servicio requiere una organización.";

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Builds the exception.
     */
    public OrganizationRequiredException() {
        super(HttpStatus.FORBIDDEN, MarketErrorCode.FORBIDDEN, Map.of(), DETAIL);
    }
}
