package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ItemIconRulesTest {

    @Test
    void absentOrValidIcon_should_haveNoViolations() {
        assertThat(ItemIconRules.violations(4, null, null)).isEmpty();
        assertThat(ItemIconRules.violations(4, 1, ItemIcon.DEFAULT_VARIANT)).isEmpty();
        assertThat(ItemIconRules.violations(4, 4, "crimson")).isEmpty();
    }

    @Test
    void shapeOutOfRange_should_nameTheFieldAndItsRange() {
        for (int shape : List.of(0, 5)) {
            assertThat(ItemIconRules.violations(4, shape, null)).singleElement().satisfies(error -> {
                assertThat(error.getField()).isEqualTo(ItemIconRules.FIELD_SHAPE);
                assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                assertThat(error.getMessage()).contains("entre 1 y 4");
                assertThat(error.getParams()).containsEntry("min", 1).containsEntry("max", 4);
            });
        }
    }

    @Test
    void unknownVariant_should_listTheAcceptedOnes() {
        assertThat(ItemIconRules.violations(4, null, "gold")).singleElement().satisfies(error -> {
            assertThat(error.getField()).isEqualTo(ItemIconRules.FIELD_VARIANT);
            assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
            assertThat(error.getParams()).containsEntry("allowed", ItemIcon.VARIANTS);
        });
    }

    @Test
    void freeTint_should_beAcceptedForItemsOnly() {
        assertThat(ItemIconRules.violations(4, 2, "#e03131", true)).isEmpty();
        assertThat(ItemIconRules.violations(6, 1, "#e03131")).singleElement()
                .satisfies(error -> assertThat(error.getMessage()).isEqualTo(ItemIconRules.MSG_VARIANT));
    }

    @Test
    void malformedTint_should_nameThePattern() {
        for (String variant : List.of("#E03131", "#e0313", "e03131", "#e03131ff", "red")) {
            assertThat(ItemIconRules.violations(4, null, variant, true)).singleElement().satisfies(error -> {
                assertThat(error.getField()).isEqualTo(ItemIconRules.FIELD_VARIANT);
                assertThat(error.getMessage()).isEqualTo(ItemIconRules.MSG_VARIANT_OR_TINT);
                assertThat(error.getParams()).containsEntry("pattern", "#rrggbb");
            });
        }
    }

    @Test
    void bothWrong_should_reportTheShapeFirst() {
        assertThat(ItemIconRules.violations(4, 9, "gold")).extracting(FieldErrorApi::getField)
                .containsExactly(ItemIconRules.FIELD_SHAPE, ItemIconRules.FIELD_VARIANT);
    }
}
