package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Gate for the item icon in {@code ITEM_CONFIRMED} (US-13382 T04, DEC-046
 * §6). On by default since Accounting stores {@code icon_shape} /
 * {@code icon_variant} (tpi-accounting#390); turning
 * {@code market.events.item-confirmed.icon.enabled} off sends the event
 * without both fields.
 */
@Component
public class ItemConfirmedIconPolicy {

    /**
     * Whether the icon travels in {@code ITEM_CONFIRMED}.
     */
    private final boolean enabled;

    /**
     * Constructs the policy.
     *
     * @param iconEnabled value of {@code market.events.item-confirmed.icon.enabled}
     */
    public ItemConfirmedIconPolicy(
            @Value("${market.events.item-confirmed.icon.enabled:true}") boolean iconEnabled) {
        this.enabled = iconEnabled;
    }

    /**
     * Adds the icon copied on the order, goal or auction to the payload. A
     * {@code null} value stays absent from the JSON.
     *
     * @param payload the payload built by a producer
     * @param iconShape the copy's icon shape, possibly {@code null}
     * @param iconVariant the copy's icon variant, possibly {@code null}
     * @return the same payload while the property is off, otherwise a copy
     *         carrying both values
     */
    public ItemConfirmedPayloadDto withIcon(ItemConfirmedPayloadDto payload, Integer iconShape,
            String iconVariant) {
        if (!enabled) {
            return payload;
        }
        return payload.toBuilder().iconShape(iconShape).iconVariant(iconVariant).build();
    }
}
