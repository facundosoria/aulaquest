package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a student buys a boost in {@code TTL} mode while
 * {@code market.offers.ttl-boost.enabled} is off (US-7697 T01): Accounting
 * cannot consume a TTL boost yet (G12-HU88), so Mercado does not sell it.
 */
public class TtlBoostUnavailableException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Constructs the exception for the offer that cannot be bought.
     *
     * @param offerId identifier of the TTL boost offer
     */
    public TtlBoostUnavailableException(Long offerId) {
        this(params("offerId", offerId),
                String.format("La oferta con id '%s' es un boost por tiempo, que todavía no está disponible.", offerId));
    }

    /**
     * Constructs the exception with its parameters and message.
     *
     * @param params identifier of what cannot be bought
     * @param message Spanish message for the client
     */
    private TtlBoostUnavailableException(Map<String, Object> params, String message) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_TTL_BOOST_UNAVAILABLE, params, message);
    }

    /**
     * The exception for a chest with a TTL boost among its prizes
     * (US-12004 T04): it cannot be opened until the flag is on.
     *
     * @param chestId identifier of the chest
     * @return the exception
     */
    public static TtlBoostUnavailableException forChest(Long chestId) {
        return new TtlBoostUnavailableException(params("chestId", chestId), String.format(
                "El cofre con id '%s' tiene un boost por tiempo entre sus premios, que todavía no está disponible.",
                chestId));
    }
}
