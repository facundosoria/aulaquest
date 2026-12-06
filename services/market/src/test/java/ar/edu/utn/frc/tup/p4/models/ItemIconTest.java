package ar.edu.utn.frc.tup.p4.models;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** The derived shape mirrors the V28 and V29 cuts (DEC-046 §4, Task #13385). */
class ItemIconTest {

    @ParameterizedTest(name = "{0} charges={1} lives={2} multiplier={3} -> {4}")
    @CsvSource({
        "SHIELD, 6, , , 4",
        "SHIELD, 2, , , 2",
        "SHIELD, , , , 1",
        "SHIELD, 0, , , 1",
        "LIFE, , 2, , 2",
        "LIFE, , 5, , 3",
        "LIFE, , , , 1",
        "BOOST_XP, , , 1.25, 1",
        "BOOST_XP, , , 1.50, 2",
        "BOOST_XP, , , 1.75, 2",
        "BOOST_COINS, , , 2.00, 3",
        "BOOST_COINS, , , , 1",
        "AI_CREDITS, , , , 1"
    })
    void derivedShape_should_followTheFrontendCuts(ItemType type, Integer charges, Integer lives,
                                                   BigDecimal multiplier, int expected) {
        assertThat(ItemIcon.derivedShape(type, charges, lives, multiplier)).isEqualTo(expected);
    }
}
