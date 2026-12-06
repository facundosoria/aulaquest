package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Coded rejection emitted by the pure auction-bid admission policy (US-8395).
 */
public class AuctionBidAdmissionException extends MarketException {

    /** Serialization identifier. */
    private static final long serialVersionUID = 1L;

    /**
     * Builds one stable bid rejection.
     *
     * @param status HTTP status of the rejection
     * @param code stable market error code
     * @param params values that explain the rejected boundary
     * @param message user-facing explanation
     */
    public AuctionBidAdmissionException(HttpStatus status, MarketErrorCode code,
                                        Map<String, Object> params, String message) {
        super(status, code, params, message);
    }
}
