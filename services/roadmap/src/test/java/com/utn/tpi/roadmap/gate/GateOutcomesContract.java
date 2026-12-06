package com.utn.tpi.roadmap.gate;

import com.utn.tpi.roadmap.models.GateReason;
import com.utn.tpi.roadmap.support.GateRoadmapFixture.Profile;
import com.utn.tpi.roadmap.support.SqlStatementRecorder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static com.utn.tpi.roadmap.support.GateRoadmapFixture.TOPICS_PER_UNIT;
import static com.utn.tpi.roadmap.support.GateRoadmapFixture.UNITS;
import static com.utn.tpi.roadmap.support.GateRoadmapFixture.UNIT_4_MIN_XP;
import static com.utn.tpi.roadmap.support.GateRoadmapFixture.UNIT_8_MIN_XP;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Lo que el gate responde sobre el roadmap de 150 nodos se compara contra un oráculo escrito aparte,
 * con la caché de reglas siempre activa.
 */
abstract class GateOutcomesContract extends GateRoadmapTest {

    @Test
    @DisplayName("los seis alumnos reciben en los 150 nodos el motivo que dicen las reglas del fixture")
    void everyStudentGetsTheDocumentedOutcomeOnEveryNode() {
        List<String> mismatches = new ArrayList<>();
        Map<Profile, Integer> eligible = new EnumMap<>(Profile.class);
        for (Profile student : Profile.values()) {
            eligible.put(student, 0);
            for (int unit = 1; unit <= UNITS; unit++) {
                for (int topic = 1; topic <= TOPICS_PER_UNIT; topic++) {
                    var actual = gate(student, roadmap.node(unit, topic));
                    GateReason expected = expectedReason(student, unit, topic);
                    if (actual.reason() != expected || actual.eligible() != (expected == null)) {
                        mismatches.add(student + " U" + unit + "T" + topic + ": esperaba " + expected
                                + " y fue " + actual.reason());
                    }
                    eligible.merge(student, actual.eligible() ? 1 : 0, Integer::sum);
                }
            }
        }
        assertThat(mismatches).isEmpty();
        assertThat(eligible).containsEntry(Profile.ALL_DONE, 150).containsEntry(Profile.NEWBIE, 1)
                .containsEntry(Profile.HALFWAY, 76).containsEntry(Profile.LOW_XP, 45)
                .containsEntry(Profile.ENOUGH_XP, 46).containsEntry(Profile.NEARLY_DONE, 136);
    }

    @Test
    @DisplayName("una consulta en caliente no lee las tablas de reglas")
    void aWarmGateQueryDoesNotReadTheRuleTables() {
        var node = roadmap.node(10, 5);
        gate(Profile.NEARLY_DONE, node);

        List<String> statements = SqlStatementRecorder.capture(() -> gate(Profile.NEARLY_DONE, node));

        assertThat(statements).isNotEmpty();
        assertThat(statements).noneMatch(SqlStatementRecorder::readsRules);
    }

    // Oráculo: quien completó k unidades ya está adentro de ellas; la k+1 le queda abierta si alcanza el
    // XP de la unidad (solo piden la 4 y la 8) y ahí cada tema exige el anterior; las demás, bloqueadas.
    private static GateReason expectedReason(Profile student, int unit, int topic) {
        int done = student.completedUnits();
        if (unit <= done) {
            return null;
        }
        long minXp = unit == 4 ? UNIT_4_MIN_XP : unit == 8 ? UNIT_8_MIN_XP : 0L;
        if (unit != done + 1 || student.xp() < minXp) {
            return GateReason.UNIT_PREREQUISITE_PENDING;
        }
        return topic == 1 ? null : GateReason.PREREQUISITE_PENDING;
    }
}
