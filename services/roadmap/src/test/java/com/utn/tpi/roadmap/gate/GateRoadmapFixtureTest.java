package com.utn.tpi.roadmap.gate;

import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.NodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.rules.RuleElementType;
import com.utn.tpi.roadmap.rules.RuleGroup;
import com.utn.tpi.roadmap.rules.RuleLeaf;
import com.utn.tpi.roadmap.rules.RuleOwnerType;
import com.utn.tpi.roadmap.rules.RuleTreeStore;
import com.utn.tpi.roadmap.support.GateRoadmapFixture.Profile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.utn.tpi.roadmap.rules.RuleGroup.and;
import static com.utn.tpi.roadmap.rules.RuleGroup.or;
import static com.utn.tpi.roadmap.support.GateRoadmapFixture.UNIT_4_MIN_XP;
import static com.utn.tpi.roadmap.support.GateRoadmapFixture.UNIT_8_MIN_XP;
import static org.assertj.core.api.Assertions.assertThat;

/** El roadmap de T-20.4 cumple lo que documenta: 150 nodos, reglas combinadas y alumnos con progreso variado. */
class GateRoadmapFixtureTest extends GateRoadmapTest {

    @Autowired
    private RuleTreeStore rules;

    @Autowired
    private NodeRepository nodes;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Test
    @DisplayName("tiene diez unidades de quince nodos obligatorios, 150 en total y todos distintos")
    void hasOneHundredFiftyDistinctMandatoryNodes() {
        List<UUID> ids = roadmap.allNodeIds();

        assertThat(roadmap.unitIds()).hasSize(10);
        assertThat(roadmap.topicIds()).allSatisfy(unit -> assertThat(unit).hasSize(15));
        assertThat(ids).hasSize(150).doesNotHaveDuplicates();
        assertThat(nodes.findAllById(ids)).hasSize(150).allMatch(node -> node.isMandatory() && node.isAvailable());
    }

    @Test
    @DisplayName("las unidades se encadenan, la 4 y la 8 piden XP y la 10 es U9 y (U7 o U8)")
    void unitsCarryTheDocumentedRules() {
        assertThat(unitRule(1)).isEmpty();
        assertThat(unitRule(2)).contains(and(sectionLeaf(roadmap.unit(1))));
        assertThat(unitRule(4)).contains(and(sectionLeaf(roadmap.unit(3))).withMinXp(UNIT_4_MIN_XP));
        assertThat(unitRule(8)).contains(and(sectionLeaf(roadmap.unit(7))).withMinXp(UNIT_8_MIN_XP));
        assertThat(unitRule(10)).contains(and(sectionLeaf(roadmap.unit(9)),
                or(sectionLeaf(roadmap.unit(7)), sectionLeaf(roadmap.unit(8)))));
    }

    @Test
    @DisplayName("los temas encadenan al anterior y los múltiplos de cinco son A y (B o C)")
    void topicsCarryTheDocumentedRules() {
        assertThat(nodeRule(3, 1)).isEmpty();
        assertThat(nodeRule(3, 7)).contains(and(nodeLeaf(roadmap.node(3, 6))));
        assertThat(nodeRule(3, 10)).contains(and(nodeLeaf(roadmap.node(3, 9)),
                or(nodeLeaf(roadmap.node(3, 8)), nodeLeaf(roadmap.node(3, 7)))));
        assertThat(nodeRule(3, 10).orElseThrow().depth()).isEqualTo(2);
        assertThat(roadmap.allNodeIds().stream().filter(id -> rules.find(id, RuleOwnerType.NODE).isPresent()))
                .hasSize(140);
    }

    @Test
    @DisplayName("los seis alumnos están matriculados con su XP y sus nodos completados")
    void studentsHaveTheirProgress() {
        for (Profile student : Profile.values()) {
            var enrollment = studentCourses.findByCourseCohortIdAndStudentId(roadmap.courseCohortId(),
                    student.studentId()).orElseThrow();
            var done = new HashSet<>(completedNodes.findAll().stream()
                    .filter(row -> row.getStudentId().equals(student.studentId()))
                    .map(row -> row.getNodeId()).toList());
            done.retainAll(roadmap.allNodeIds());

            assertThat(enrollment.isActive()).as(student.name()).isTrue();
            assertThat(enrollment.getTotalXp()).as(student.name()).isEqualTo(student.xp());
            assertThat(done).as(student.name()).hasSize(student.completedUnits() * 15);
        }
    }

    private Optional<RuleGroup> unitRule(int unit) {
        return rules.find(roadmap.unit(unit), RuleOwnerType.SECTION);
    }

    private Optional<RuleGroup> nodeRule(int unit, int topic) {
        return rules.find(roadmap.node(unit, topic), RuleOwnerType.NODE);
    }

    private static RuleLeaf nodeLeaf(UUID elementId) {
        return new RuleLeaf(elementId, RuleElementType.NODE);
    }

    private static RuleLeaf sectionLeaf(UUID elementId) {
        return new RuleLeaf(elementId, RuleElementType.SECTION);
    }
}
