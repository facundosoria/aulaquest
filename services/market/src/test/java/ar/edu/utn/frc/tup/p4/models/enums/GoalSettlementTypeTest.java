package ar.edu.utn.frc.tup.p4.models.enums;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("GoalSettlementType: settlement types for collective goals")
class GoalSettlementTypeTest {

    @Test
    @DisplayName("enum exposes expected constants")
    void enumExposesExpectedConstants() {
        assertThat(GoalSettlementType.values())
                .containsExactly(
                        GoalSettlementType.GOAL_REACHED,
                        GoalSettlementType.GOAL_FORFEITED
                );
    }

    @Test
    @DisplayName("valueOf parses correctly")
    void valueOfParsesCorrectly() {
        assertThat(GoalSettlementType.valueOf("GOAL_REACHED"))
                .isEqualTo(GoalSettlementType.GOAL_REACHED);
        assertThat(GoalSettlementType.valueOf("GOAL_FORFEITED"))
                .isEqualTo(GoalSettlementType.GOAL_FORFEITED);
    }
}
