package ar.edu.utn.frc.tup.p4.assessment.robotskin.application;

import java.util.Arrays;
import java.util.Optional;

/**
 * Skins of the robot that the desktop can equip. The identifiers are the contract between the
 * Market, Roadmap, this service and the desktop app. The blue one is the free default and is never
 * a purchasable item.
 */
@SuppressWarnings("PMD.CommentSize")
public enum RobotSkin {

    /** Free default skin. */
    ROBOT_SKIN_BLUE(false),
    /** Red skin, bought in the Market. */
    ROBOT_SKIN_RED(true),
    /** Silver skin, bought in the Market. */
    ROBOT_SKIN_SILVER(true),
    /** Gold skin, bought in the Market. */
    ROBOT_SKIN_GOLD(true);

    /** Whether the skin has to be bought before it can be equipped. */
    private final boolean paid;

    RobotSkin(boolean paidSkin) {
        this.paid = paidSkin;
    }

    /**
     * Tells whether the skin has to be owned to be equipped.
     * @return true for the skins sold in the Market
     */
    public boolean isPaid() {
        return paid;
    }

    /**
     * Finds a skin by its wire identifier.
     * @param id the identifier received from a client or a peer service
     * @return the skin, or empty when the identifier is unknown
     */
    public static Optional<RobotSkin> find(String id) {
        return Arrays.stream(values()).filter(skin -> skin.name().equals(id)).findFirst();
    }
}
