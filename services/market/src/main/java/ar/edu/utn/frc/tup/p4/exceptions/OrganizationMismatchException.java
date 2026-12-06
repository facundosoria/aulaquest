package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when the {@code organization_id} query parameter of a tenant request
 * differs from the organization the Gateway wrote in {@code X-Organization-Id}.
 * The header is the only source of the organization; the query is only
 * compared. Answered {@code 403 organization-mismatch}. The organizations are
 * never echoed back.
 */
public class OrganizationMismatchException extends MarketException {

    /**
     * Detail of the answer.
     */
    public static final String DETAIL = "La organización indicada no coincide con la del solicitante.";

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Builds the exception.
     */
    public OrganizationMismatchException() {
        super(HttpStatus.FORBIDDEN, MarketErrorCode.FORBIDDEN, Map.of(), DETAIL);
    }
}
