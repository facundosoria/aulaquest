package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Kill switch for auctions whose losing bids pay their hold (DEC-048). The
 * flag {@code market.auctions.losing-bids-pay.enabled} is off by default;
 * while it is off, no auction can be launched, drafted, scheduled or opened
 * with {@code losing_bids_pay}. Enable it after the student warning and
 * Accounting's dedicated debit type are available.
 */
@Component
public class LosingBidsPayPolicy {

    /** Field reported on a rejected request. */
    static final String FIELD = "losing_bids_pay";

    /** Whether auctions whose losing bids pay are enabled. */
    private final boolean enabled;

    /**
     * Constructs the policy.
     *
     * @param losingBidsPayEnabled whether the losing bids may pay
     *        ({@code market.auctions.losing-bids-pay.enabled})
     */
    public LosingBidsPayPolicy(@Value("${market.auctions.losing-bids-pay.enabled}") boolean losingBidsPayEnabled) {
        this.enabled = losingBidsPayEnabled;
    }

    /**
     * Rejects an auction whose losing bids pay while the flag is off.
     *
     * @param losingBidsPay value requested or stored for the auction
     * @throws InvalidRequestException on {@code losing_bids_pay}
     */
    public void requireAvailable(boolean losingBidsPay) {
        if (losingBidsPay && !enabled) {
            throw new InvalidRequestException(FIELD,
                    "Las subastas en las que pagan las ofertas perdedoras todavía no están disponibles.",
                    MarketErrorCode.VALIDATION_INVALID_VALUE, MarketException.params("allowed", List.of(false)));
        }
    }
}

