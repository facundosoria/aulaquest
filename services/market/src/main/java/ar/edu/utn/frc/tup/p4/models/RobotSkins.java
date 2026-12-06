package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;

import java.util.List;
import java.util.Optional;

/**
 * Catalog of the paid robot skins of the practical challenge: the single
 * source of the skin / template mapping and of the default prices. The blue
 * skin is the free default and is not an item, so it is not listed. The
 * prices are repeated in migration V60 and in
 * {@code seed/base-templates.json}; a test compares the three sources to
 * catch a divergence.
 */
public final class RobotSkins {

    /** Canonical identifier of the red skin. */
    public static final String RED = "ROBOT_SKIN_RED";

    /** Canonical identifier of the silver skin. */
    public static final String SILVER = "ROBOT_SKIN_SILVER";

    /** Canonical identifier of the gold skin. */
    public static final String GOLD = "ROBOT_SKIN_GOLD";

    /** Default price of the red skin, in coins. */
    public static final int RED_PRICE = 150;

    /** Default price of the silver skin, in coins. */
    public static final int SILVER_PRICE = 400;

    /** Default price of the gold skin, in coins. */
    public static final int GOLD_PRICE = 900;

    /** The three paid skins, from the cheapest to the most expensive. */
    public static final List<Skin> ALL = List.of(
            new Skin(RED, "tpl-skin-robot-red", "robot-red", RED_PRICE),
            new Skin(SILVER, "tpl-skin-robot-silver", "robot-silver", SILVER_PRICE),
            new Skin(GOLD, "tpl-skin-robot-gold", "robot-gold", GOLD_PRICE));

    /**
     * Utility class, not instantiable.
     */
    private RobotSkins() {
    }

    /**
     * Resolves the skin a template sells.
     *
     * @param templateId template identifier, may be {@code null}
     * @return the skin id, empty when the template is not a skin
     */
    public static Optional<String> skinIdOfTemplate(String templateId) {
        return ofTemplate(templateId).map(Skin::skinId);
    }

    /**
     * Resolves the template that sells a skin.
     *
     * @param skinId canonical skin identifier, may be {@code null}
     * @return the template id, empty when the skin is not a paid one
     */
    public static Optional<String> templateIdOfSkin(String skinId) {
        return ALL.stream().filter(skin -> skin.skinId().equals(skinId)).map(Skin::templateId).findFirst();
    }

    /**
     * Resolves a template to its skin with all its data.
     *
     * @param templateId template identifier, may be {@code null}
     * @return the skin, empty when the template is not a skin
     */
    public static Optional<Skin> ofTemplate(String templateId) {
        return ALL.stream().filter(skin -> skin.templateId().equals(templateId)).findFirst();
    }

    /**
     * Lists the templates of the skins.
     *
     * @return template identifiers, in the order of {@link #ALL}
     */
    public static List<String> templateIds() {
        return ALL.stream().map(Skin::templateId).toList();
    }

    /**
     * Skin an offer sells, for the DTOs: only skin offers have one.
     *
     * @param itemType type of the offer
     * @param templateId template of the offer
     * @return the skin id, or {@code null} when the offer is not a skin
     */
    public static String skinIdOfOffer(ItemType itemType, String templateId) {
        return itemType == ItemType.ROBOT_SKIN ? skinIdOfTemplate(templateId).orElse(null) : null;
    }

    /**
     * A paid skin.
     *
     * @param skinId canonical identifier shared between the microservices
     * @param templateId base template that sells it
     * @param icon icon of the template
     * @param defaultPrice default price in coins
     */
    public record Skin(String skinId, String templateId, String icon, int defaultPrice) {
    }
}
