package ar.edu.utn.frc.tup.p4.exceptions;

import org.springframework.http.HttpStatus;

/**
 * Thrown when buying a robot skin the student already owns (a confirmed
 * order in any course of the organization) or already has in flight: 409
 * {@link MarketErrorCode#MARKET_ROBOT_SKIN_ALREADY_OWNED}. It is raised
 * before stock is reserved and before the hold is requested, so the student
 * is never charged twice.
 */
public class RobotSkinAlreadyOwnedException extends MarketException {

    /**
     * Serial version UID for serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Student-facing message.
     */
    public static final String MESSAGE = "Ya tenés esta skin.";

    /**
     * Builds the exception for a skin.
     *
     * @param skinId canonical identifier of the repeated skin
     */
    public RobotSkinAlreadyOwnedException(String skinId) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_ROBOT_SKIN_ALREADY_OWNED,
                params("skinId", skinId), MESSAGE);
    }

    /**
     * Builds the exception for a skin when a unique index settled the race.
     *
     * @param skinId canonical identifier of the repeated skin
     * @param cause the integrity violation that settled the race
     */
    public RobotSkinAlreadyOwnedException(String skinId, Throwable cause) {
        super(HttpStatus.CONFLICT, MarketErrorCode.MARKET_ROBOT_SKIN_ALREADY_OWNED,
                params("skinId", skinId), MESSAGE, cause);
    }
}
