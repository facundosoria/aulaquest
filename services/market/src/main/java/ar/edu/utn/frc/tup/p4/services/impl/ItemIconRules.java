package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.MarketException;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;

import java.util.ArrayList;
import java.util.List;

/**
 * Checks of the icon fields of a request, shared by offers and chests so both
 * answer with the same fields, codes and params (DEC-046).
 */
public final class ItemIconRules {

    /** Wire name of the shape field. */
    public static final String FIELD_SHAPE = "icon_shape";

    /** Wire name of the colour field. */
    public static final String FIELD_VARIANT = "icon_variant";

    /** Message of an unknown colour. */
    public static final String MSG_VARIANT = "El color del ícono no es uno de los admitidos.";

    /** Message of an unknown colour where a free tint is also accepted. */
    public static final String MSG_VARIANT_OR_TINT =
            "El color del ícono debe ser uno de los admitidos o un color #rrggbb en minúsculas.";

    private ItemIconRules() {
    }

    /**
     * Lists what is wrong with the icon fields of a chest, which keeps the
     * kit's colours; absent fields are not checked.
     *
     * @param maxShape highest shape accepted
     * @param shape requested shape, null when absent
     * @param variant requested variant id, null when absent
     * @return the violations, the shape first; empty when both are valid
     */
    public static List<FieldErrorApi> violations(int maxShape, Integer shape, String variant) {
        return violations(maxShape, shape, variant, false);
    }

    /**
     * Lists what is wrong with the icon fields; absent fields are not checked.
     *
     * @param maxShape highest shape accepted
     * @param shape requested shape, null when absent
     * @param variant requested variant id, null when absent
     * @param allowTint whether a {@code #rrggbb} tint is accepted (items)
     * @return the violations, the shape first; empty when both are valid
     */
    public static List<FieldErrorApi> violations(int maxShape, Integer shape, String variant, boolean allowTint) {
        List<FieldErrorApi> errors = new ArrayList<>();
        if (shape != null && (shape < ItemIcon.DEFAULT_SHAPE || shape > maxShape)) {
            errors.add(FieldErrorApi.of(FIELD_SHAPE,
                    "La forma del ícono debe estar entre " + ItemIcon.DEFAULT_SHAPE + " y " + maxShape + ".",
                    MarketErrorCode.VALIDATION_OUT_OF_RANGE,
                    MarketException.params("min", ItemIcon.DEFAULT_SHAPE, "max", maxShape)));
        }
        boolean tint = allowTint && ItemIcon.isTint(variant);
        if (variant != null && !tint && !ItemIcon.VARIANTS.contains(variant)) {
            errors.add(allowTint
                    ? FieldErrorApi.of(FIELD_VARIANT, MSG_VARIANT_OR_TINT, MarketErrorCode.VALIDATION_INVALID_VALUE,
                            MarketException.params("allowed", ItemIcon.VARIANTS, "pattern", "#rrggbb"))
                    : FieldErrorApi.of(FIELD_VARIANT, MSG_VARIANT, MarketErrorCode.VALIDATION_INVALID_VALUE,
                            MarketException.params("allowed", ItemIcon.VARIANTS)));
        }
        return errors;
    }

    /**
     * Same as {@link #violations(int, Integer, String)} for icon fields nested
     * in another object, such as {@code lot.} or {@code reward_item.}.
     *
     * @param prefix path prepended to each field, ending with a dot
     * @param maxShape highest shape accepted
     * @param shape requested shape, null when absent
     * @param variant requested variant id, null when absent
     * @return the violations with prefixed fields, the shape first
     */
    public static List<FieldErrorApi> violations(String prefix, int maxShape, Integer shape, String variant) {
        return violations(maxShape, shape, variant).stream()
                .map(e -> FieldErrorApi.of(prefix + e.getField(), e.getMessage(), e.getCode(), e.getParams()))
                .toList();
    }
}
