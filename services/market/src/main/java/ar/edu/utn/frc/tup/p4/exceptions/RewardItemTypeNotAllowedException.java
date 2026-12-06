package ar.edu.utn.frc.tup.p4.exceptions;

import lombok.Getter;
import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Thrown when a collective goal's reward item is of a disallowed item type
 * or boost modality (D28, US-9465): 400
 * {@link MarketErrorCode#MARKET_GOAL_REWARD_TYPE_NOT_ALLOWED}.
 */
@Getter
public class RewardItemTypeNotAllowedException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Default offending field name.
     */
    public static final String DEFAULT_FIELD = "reward_item";

    /**
     * Name of the offending field.
     */
    private final String field;

    /**
     * Constructs the exception with a default field name of {@code reward_item}.
     *
     * @param message explanatory error message
     */
    public RewardItemTypeNotAllowedException(String message) {
        this(DEFAULT_FIELD, message);
    }

    /**
     * Constructs the exception with the specified field and explanatory message.
     *
     * @param fieldName name of the offending field
     * @param message explanatory error message
     */
    public RewardItemTypeNotAllowedException(String fieldName, String message) {
        super(HttpStatus.BAD_REQUEST, MarketErrorCode.MARKET_GOAL_REWARD_TYPE_NOT_ALLOWED, Map.of(), message);
        this.field = fieldName != null ? fieldName : DEFAULT_FIELD;
    }
}
