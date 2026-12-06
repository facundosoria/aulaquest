package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Icon chosen by the professor (DEC-046): a shape, picked among the drawings
 * the UI kit has for the item type or for a chest, and a colour variant, one
 * of the kit's {@code ItemIconVariant} ids or, for an item, a free tint
 * written {@code #rrggbb} in lower case. Presentation only: it never changes
 * the item's effect or the chest's draw.
 */
public final class ItemIcon {

    /**
     * Shape stored when the request omits it, also the lowest one.
     */
    public static final int DEFAULT_SHAPE = 1;

    /**
     * Variant stored when the request omits it.
     */
    public static final String DEFAULT_VARIANT = "default";

    /**
     * Default icon identifier for AI credits.
     */
    public static final String AI_CREDITS_ICON = "brain";

    /**
     * Variant ids accepted for every item type and chest, in the kit's order.
     */
    public static final List<String> VARIANTS =
            List.of(DEFAULT_VARIANT, "azure", "amethyst", "amber", "emerald", "crimson");

    /**
     * A free tint: six lower-case hex digits after {@code #}. The frontend
     * paints the kit's sprite with a ramp built around it.
     */
    private static final Pattern TINT = Pattern.compile("^#[0-9a-f]{6}$");

    /**
     * Storage length of a variant id; a tint takes seven characters.
     */
    public static final int VARIANT_LENGTH = 16;

    /**
     * Highest shape of a chest. The shape is the 1-based position in the
     * kit's {@code ITEM_ICON_CHEST_KINDS}: {@code chest}, {@code chest-cheap},
     * {@code chest-iron}, {@code chest-emerald}, {@code chest-coins} and
     * {@code chest-hearts}.
     */
    public static final int CHEST_MAX_SHAPE = 6;

    /**
     * Highest shape of a shield.
     */
    private static final int SHIELD_MAX_SHAPE = 4;

    /**
     * Highest shape of a life or a boost.
     */
    private static final int OTHER_MAX_SHAPE = 3;

    /**
     * Boost shape between the two multiplier caps.
     */
    private static final int MID_BOOST_SHAPE = 2;

    /**
     * Highest multiplier drawn with the first boost shape.
     */
    private static final BigDecimal LOW_MULTIPLIER_CAP = new BigDecimal("1.25");

    /**
     * Highest multiplier drawn with the middle boost shape.
     */
    private static final BigDecimal MID_MULTIPLIER_CAP = new BigDecimal("1.75");

    /**
     * Prevents instantiation of this constants holder.
     */
    private ItemIcon() {
    }

    /**
     * Whether a variant is a free tint rather than one of the kit's ids.
     *
     * @param variant requested variant, may be null
     * @return true for {@code #rrggbb} in lower case
     */
    public static boolean isTint(String variant) {
        return variant != null && TINT.matcher(variant).matches();
    }

    /**
     * Highest shape the kit draws for an item type.
     *
     * @param itemType item category
     * @return 4 for a shield, 3 for a life or a boost
     */
    public static int maxShape(ItemType itemType) {
        return itemType == ItemType.SHIELD ? SHIELD_MAX_SHAPE : OTHER_MAX_SHAPE;
    }

    /**
     * Shape the frontend derives from an item's strength, for a copy with no
     * source offer; mirrors the cuts of V29 and V30.
     *
     * @param itemType item category
     * @param charges shield charges, may be null
     * @param livesGranted lives of a life, may be null
     * @param multiplier boost multiplier, may be null
     * @return a shape within {@link #maxShape(ItemType)}
     */
    public static int derivedShape(ItemType itemType, Integer charges, Integer livesGranted,
                                   BigDecimal multiplier) {
        if (itemType == ItemType.AI_CREDITS) {
            return DEFAULT_SHAPE;
        }
        if (itemType == ItemType.SHIELD || itemType == ItemType.LIFE) {
            Integer strength = itemType == ItemType.SHIELD ? charges : livesGranted;
            int count = strength == null ? DEFAULT_SHAPE : strength;
            return Math.max(DEFAULT_SHAPE, Math.min(maxShape(itemType), count));
        }
        if (multiplier == null || multiplier.compareTo(LOW_MULTIPLIER_CAP) <= 0) {
            return DEFAULT_SHAPE;
        }
        return multiplier.compareTo(MID_MULTIPLIER_CAP) <= 0 ? MID_BOOST_SHAPE : OTHER_MAX_SHAPE;
    }
}
