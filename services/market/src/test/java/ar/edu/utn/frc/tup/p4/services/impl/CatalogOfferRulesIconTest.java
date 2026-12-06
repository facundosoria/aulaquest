package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.CatalogValidationException;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.BaseTemplateRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.Mockito.mock;

@DisplayName("CatalogOfferRules.validateIcon: shape range per item type and kit variants (US-13382 T02)")
class CatalogOfferRulesIconTest {

    private final CatalogOfferRules rules =
            new CatalogOfferRules(mock(BaseTemplateRepository.class), mock(OrderRepository.class));

    @ParameterizedTest
    @CsvSource({"SHIELD,1", "SHIELD,4", "LIFE,3", "BOOST_XP,2", "BOOST_COINS,3"})
    void shapeWithinTheTypeRange_should_pass(ItemType type, int shape) {
        assertThatCode(() -> rules.validateIcon(type, shape, "default")).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @CsvSource({"SHIELD,0,4", "SHIELD,5,4", "LIFE,4,3", "BOOST_XP,4,3", "BOOST_COINS,0,3"})
    void shapeOutsideTheTypeRange_should_beRejected_withItsBounds(ItemType type, int shape, int max) {
        assertThatThrownBy(() -> rules.validateIcon(type, shape, null))
                .asInstanceOf(type(CatalogValidationException.class))
                .satisfies(ex -> {
                    assertThat(ex.getField()).isEqualTo("icon_shape");
                    assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
                    assertThat(ex.getFieldParams()).isEqualTo(Map.of("min", 1, "max", max));
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "azure", "amethyst", "amber", "emerald", "crimson"})
    void everyKitVariant_should_pass_forAnyType(String variant) {
        for (ItemType type : ItemType.values()) {
            assertThatCode(() -> rules.validateIcon(type, null, variant)).doesNotThrowAnyException();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"#e03131", "#000000", "#ffffff"})
    void freeTint_should_pass_forAnyType(String variant) {
        for (ItemType type : ItemType.values()) {
            assertThatCode(() -> rules.validateIcon(type, null, variant)).doesNotThrowAnyException();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"gold", "Azure", "", " default", "#E03131", "#e0313"})
    void unknownVariant_should_beRejected_listingTheAllowedIds(String variant) {
        assertThatThrownBy(() -> rules.validateIcon(ItemType.SHIELD, null, variant))
                .asInstanceOf(type(CatalogValidationException.class))
                .satisfies(ex -> {
                    assertThat(ex.getField()).isEqualTo("icon_variant");
                    assertThat(ex.getFieldCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
                    assertThat(ex.getFieldParams()).isEqualTo(Map.of("allowed",
                            List.of("default", "azure", "amethyst", "amber", "emerald", "crimson"),
                            "pattern", "#rrggbb"));
                });
    }

    @Test
    void absentFields_should_pass() {
        assertThatCode(() -> rules.validateIcon(ItemType.LIFE, null, null)).doesNotThrowAnyException();
    }

    @Test
    void itemIcon_should_exposeTheKitDefaults() {
        assertThat(ItemIcon.DEFAULT_SHAPE).isEqualTo(1);
        assertThat(ItemIcon.DEFAULT_VARIANT).isEqualTo("default");
        assertThat(ItemIcon.maxShape(ItemType.SHIELD)).isEqualTo(4);
        assertThat(ItemIcon.maxShape(ItemType.LIFE)).isEqualTo(3);
    }
}
