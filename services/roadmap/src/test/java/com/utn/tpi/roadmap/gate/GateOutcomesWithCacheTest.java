package com.utn.tpi.roadmap.gate;

import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.support.GateRoadmapFixture.Built;
import com.utn.tpi.roadmap.support.GateRoadmapFixture.Profile;
import com.utn.tpi.roadmap.support.SqlStatementRecorder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.UUID;

import static com.utn.tpi.roadmap.models.GateReason.PREREQUISITE_PENDING;
import static com.utn.tpi.roadmap.models.GateReason.UNIT_PREREQUISITE_PENDING;
import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.leaf;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * El gate sobre el roadmap de 150 nodos con la caché de reglas encendida (HT-18): responde lo mismo,
 * arma la foto una sola vez y una regla editada rige en la consulta siguiente.
 */
@SpringBootTest(properties = {GateRoadmapTest.RECORD_SQL})
class GateOutcomesWithCacheTest extends GateOutcomesContract {

    @Autowired
    private RuleTreeStore rules;

    @Test
    @DisplayName("la primera consulta arma la foto en pocas sentencias y las siguientes no leen reglas")
    void theFirstQueryLoadsTheRulesOnceAndTheRestReadNone() {
        Built fresh = fixture.build(UUID.randomUUID());

        long coldReads = ruleReads(() -> gate(fresh, Profile.NEWBIE, fresh.node(1, 2)));
        long warmReads = ruleReads(() -> {
            for (int unit = 1; unit <= 10; unit++) {
                gate(fresh, Profile.HALFWAY, fresh.node(unit, 5));
                gate(fresh, Profile.LOW_XP, fresh.node(unit, 15));
            }
        });

        assertThat(coldReads).isBetween(1L, 15L);
        assertThat(warmReads).isZero();
    }

    @Test
    @DisplayName("editar la regla de un tema invalida la foto y la siguiente consulta ve la regla nueva")
    void editingATopicRuleIsSeenByTheNextQuery() {
        Built fresh = fixture.build(UUID.randomUUID());
        UUID second = fresh.node(1, 2);
        assertThat(gate(fresh, Profile.NEWBIE, second).reason()).isEqualTo(PREREQUISITE_PENDING);
        assertThat(ruleReads(() -> gate(fresh, Profile.NEWBIE, second))).isZero();

        rules.clear(second, RuleOwnerType.NODE);

        assertThat(gate(fresh, Profile.NEWBIE, second).eligible()).isTrue();
        assertThat(ruleReads(() -> gate(fresh, Profile.NEWBIE, second))).isZero();
    }

    @Test
    @DisplayName("endurecer el XP mínimo de una unidad bloquea de inmediato a quien no lo alcanza")
    void raisingAUnitMinXpBlocksTheNextQuery() {
        Built fresh = fixture.build(UUID.randomUUID());
        UUID firstOfUnit6 = fresh.node(6, 1);
        assertThat(gate(fresh, Profile.HALFWAY, firstOfUnit6).eligible()).isTrue();

        rules.replace(fresh.unit(6), RuleOwnerType.SECTION, fresh.courseCohortId(),
                and(leaf(fresh.unit(5))).withMinXp(Profile.HALFWAY.xp() + 1));

        assertThat(gate(fresh, Profile.HALFWAY, firstOfUnit6).reason()).isEqualTo(UNIT_PREREQUISITE_PENDING);
        assertThat(gate(fresh, Profile.ALL_DONE, firstOfUnit6).eligible()).isTrue();
    }

    private static long ruleReads(Runnable queries) {
        List<String> statements = SqlStatementRecorder.capture(queries);
        return statements.stream().filter(SqlStatementRecorder::readsRules).count();
    }
}
