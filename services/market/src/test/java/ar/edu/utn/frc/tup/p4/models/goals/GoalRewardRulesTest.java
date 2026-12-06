package ar.edu.utn.frc.tup.p4.models.goals;

import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GoalRewardRulesTest {

    @ParameterizedTest
    @EnumSource(BoostMode.class)
    @DisplayName("Un escudo se acepta con cualquier modo, incluso sin modo")
    void shieldIsAcceptedWhateverItsMode(BoostMode mode) {
        assertTrue(GoalRewardRules.accepts(ItemType.SHIELD, mode));
        assertTrue(GoalRewardRules.accepts(ItemType.SHIELD, null));
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"BOOST_XP", "BOOST_COINS"})
    @DisplayName("Un boost solo se acepta en modo PER_EXAM (D28)")
    void boostIsAcceptedOnlyPerExam(ItemType type) {
        assertTrue(GoalRewardRules.accepts(type, BoostMode.PER_EXAM));
        assertFalse(GoalRewardRules.accepts(type, BoostMode.TTL));
        assertFalse(GoalRewardRules.accepts(type, null));
    }

    @ParameterizedTest
    @EnumSource(value = ItemType.class, names = {"LIFE", "AI_CREDITS"})
    @DisplayName("Vidas y créditos de IA nunca son recompensa de meta")
    void otherTypesAreNeverAccepted(ItemType type) {
        assertFalse(GoalRewardRules.accepts(type, null));
        assertFalse(GoalRewardRules.accepts(type, BoostMode.PER_EXAM));
    }

    @Test
    @DisplayName("Sin tipo no se acepta, y los conjuntos no se pueden modificar")
    void nullTypeAndImmutableSets() {
        assertFalse(GoalRewardRules.accepts(null, BoostMode.PER_EXAM));
        assertEquals(BoostMode.PER_EXAM, GoalRewardRules.BOOST_MODE);
        assertThrows(UnsupportedOperationException.class, () -> GoalRewardRules.BOOST_TYPES.add(ItemType.LIFE));
        assertThrows(UnsupportedOperationException.class, () -> GoalRewardRules.ANY_MODE_TYPES.add(ItemType.LIFE));
    }
}
