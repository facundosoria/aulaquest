package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link ItemConfirmedIconPolicy} (US-13382 T04, DEC-046 §6):
 * the icon joins {@code ITEM_CONFIRMED} only while
 * {@code market.events.item-confirmed.icon.enabled} is on.
 */
class ItemConfirmedIconPolicyTest {

    private static final ItemConfirmedIconPolicy DISABLED = new ItemConfirmedIconPolicy(false);
    private static final ItemConfirmedIconPolicy ENABLED = new ItemConfirmedIconPolicy(true);

    private static ItemConfirmedPayloadDto payload() {
        return ItemConfirmedPayloadDto.builder()
                .studentId("usr-student-001")
                .courseId("COURSE_PROG4_2026")
                .orderId("42")
                .catalogItemId("7")
                .itemName("Escudo")
                .itemType(ItemType.SHIELD)
                .effect("ABSORB_FAILURE")
                .maxCharges(3)
                .aggregateOrderId(42L)
                .build();
    }

    @Test
    @DisplayName("Off: the payload comes back untouched, without the icon")
    void disabled_shouldKeepThePayloadAsIs() {
        ItemConfirmedPayloadDto original = payload();

        ItemConfirmedPayloadDto result = DISABLED.withIcon(original, 3, "amber");

        assertThat(result).isSameAs(original);
        assertThat(result.iconShape()).isNull();
        assertThat(result.iconVariant()).isNull();
    }

    @Test
    @DisplayName("On: the payload carries the copied shape and variant, everything else unchanged")
    void enabled_shouldAddTheIcon() {
        ItemConfirmedPayloadDto original = payload();

        ItemConfirmedPayloadDto result = ENABLED.withIcon(original, 3, "amber");

        assertThat(result.iconShape()).isEqualTo(3);
        assertThat(result.iconVariant()).isEqualTo("amber");
        assertThat(result).usingRecursiveComparison().ignoringFields("iconShape", "iconVariant")
                .isEqualTo(original);
    }

    @Test
    @DisplayName("On: a copy without an icon leaves both fields null, so they stay absent")
    void enabled_shouldKeepNullsForACopyWithoutIcon() {
        ItemConfirmedPayloadDto result = ENABLED.withIcon(payload(), null, null);

        assertThat(result.iconShape()).isNull();
        assertThat(result.iconVariant()).isNull();
    }
}
